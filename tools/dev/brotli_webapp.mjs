#!/usr/bin/env node
// Generates deterministic Brotli (.br) siblings for deployable Web App assets.
import fs from "node:fs";
import path from "node:path";
import zlib from "node:zlib";

const dir = process.argv[2];
if (!dir) {
  console.error("usage: brotli_webapp.mjs <dir>");
  process.exit(1);
}
const exts = new Set([".html", ".css", ".js", ".wasm", ".mjs", ".json", ".svg", ".ttf"]);
const rows = [];
function walk(current) {
  for (const entry of fs.readdirSync(current, { withFileTypes: true })) {
    const full = path.join(current, entry.name);
    if (entry.isDirectory()) {
      walk(full);
    } else if (entry.isFile() && exts.has(path.extname(entry.name)) && !entry.name.endsWith(".br")) {
      const raw = fs.readFileSync(full);
      const compressed = zlib.brotliCompressSync(raw, {
        params: {
          [zlib.constants.BROTLI_PARAM_QUALITY]: 11,
          [zlib.constants.BROTLI_PARAM_MODE]: zlib.constants.BROTLI_MODE_GENERIC,
        },
      });
      fs.writeFileSync(full + ".br", compressed);
      rows.push([path.relative(dir, full), raw.length, compressed.length]);
    }
  }
}
walk(dir);
rows.sort((a, b) => b[1] - a[1]);
for (const [name, raw, br] of rows) {
  const ratio = raw === 0 ? 0 : Math.round((br / raw) * 1000) / 10;
  console.log(`brotli ${name}: ${raw} -> ${br} bytes (${ratio}%)`);
}
