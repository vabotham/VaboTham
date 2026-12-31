#!/usr/bin/env node
// Generates deterministic Brotli (.br) siblings for deployable Web App assets.
import fs from "node:fs";
import fsp from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { promisify } from "node:util";
import zlib from "node:zlib";

const dir = process.argv[2];
if (!dir) {
  console.error("usage: brotli_webapp.mjs <dir>");
  process.exit(1);
}
const exts = new Set([".html", ".css", ".js", ".wasm", ".mjs", ".json", ".svg", ".ttf"]);
const brotliCompress = promisify(zlib.brotliCompress);
const files = [];
function walk(current) {
  for (const entry of fs.readdirSync(current, { withFileTypes: true })) {
    const full = path.join(current, entry.name);
    if (entry.isDirectory()) {
      walk(full);
    } else if (entry.isFile() && exts.has(path.extname(entry.name)) && !entry.name.endsWith(".br")) {
      files.push(full);
    }
  }
}

async function compressFile(full) {
  const raw = await fsp.readFile(full);
  const compressed = await brotliCompress(raw, {
    params: {
      [zlib.constants.BROTLI_PARAM_QUALITY]: 11,
      [zlib.constants.BROTLI_PARAM_MODE]: zlib.constants.BROTLI_MODE_GENERIC,
    },
  });
  await fsp.writeFile(full + ".br", compressed);
  return [path.relative(dir, full), raw.length, compressed.length];
}

const requestedConcurrency = Number.parseInt(process.env.BROTLI_CONCURRENCY ?? "", 10);
const cpuCount = typeof os.availableParallelism === "function" ? os.availableParallelism() : os.cpus().length;
const concurrency = Math.max(
  1,
  Number.isFinite(requestedConcurrency) && requestedConcurrency > 0
    ? requestedConcurrency
    : Math.min(4, cpuCount),
);

walk(dir);
const rows = new Array(files.length);
let nextIndex = 0;
async function worker() {
  while (true) {
    const index = nextIndex++;
    if (index >= files.length) return;
    rows[index] = await compressFile(files[index]);
  }
}
await Promise.all(Array.from({ length: Math.min(concurrency, files.length) }, () => worker()));

rows.sort((a, b) => b[1] - a[1]);
for (const [name, raw, br] of rows) {
  const ratio = raw === 0 ? 0 : Math.round((br / raw) * 1000) / 10;
  console.log(`brotli ${name}: ${raw} -> ${br} bytes (${ratio}%)`);
}
