#!/bin/sh
set -eu

CONFIG="${1:-/etc/caddy/Caddyfile}"
PORT="${SMOKE_PORT:-18080}"
export PORT

caddy validate --config "$CONFIG" --adapter caddyfile
caddy run --config "$CONFIG" --adapter caddyfile >/tmp/caddy-smoke.log 2>&1 &
PID=$!
cleanup() {
    kill "$PID" 2>/dev/null || true
    wait "$PID" 2>/dev/null || true
    rm -f /tmp/caddy-smoke.log
}
trap cleanup EXIT

req() {
    method="$1"
    path="$2"
    printf '%s %s HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n' "$method" "$path" \
        | nc -w 5 127.0.0.1 "$PORT" \
        | tr -d '\r'
}

i=0
ready=0
while [ "$i" -lt 20 ]; do
    if out="$(req GET /healthz 2>/dev/null)" && printf '%s\n' "$out" | head -n1 | grep -q ' 200 '; then
        ready=1
        break
    fi
    i=$((i + 1))
    sleep 0.25
done
if [ "$ready" -ne 1 ]; then
    printf 'FAIL Caddy failed to become ready on port %s\n' "$PORT" >&2
    cat /tmp/caddy-smoke.log >&2 || true
    exit 1
fi

check_status() {
    method="$1"
    path="$2"
    want="$3"
    out="$(req "$method" "$path")"
    line="$(printf '%s\n' "$out" | head -n1)"
    case "$line" in
        *" $want "*) ;;
        *)
            printf 'FAIL %s %s: expected status %s, got: %s\n' "$method" "$path" "$want" "$line" >&2
            cat /tmp/caddy-smoke.log >&2 || true
            exit 1
            ;;
    esac
    printf '%s\n' "$out"
}

check_header() {
    label="$1"
    out="$2"
    pattern="$3"
    if ! printf '%s\n' "$out" | grep -iqE "$pattern"; then
        printf 'FAIL %s: missing header matching /%s/\n%s\n' "$label" "$pattern" "$out" >&2
        exit 1
    fi
}

out="$(check_status GET /healthz 200)"
printf '%s\n' "$out" | tail -n1 | grep -qx 'ok' || { printf 'FAIL /healthz body\n%s\n' "$out" >&2; exit 1; }

for internal in /_headers /_redirects /app/_headers /app/_redirects; do
    check_status HEAD "$internal" 404 >/dev/null
done

out="$(check_status HEAD /app 308)"
check_header "/app" "$out" '^Location: /app/$'

out="$(check_status HEAD '/app?x=1&y=2' 308)"
check_header "/app?x=1&y=2" "$out" '^Location: /app/\?x=1&y=2$'

out="$(check_status HEAD '/app?next=%2Fboard%2F1&k=v' 308)"
check_header "/app?next=%2Fboard%2F1&k=v" "$out" '^Location: /app/\?next=%2Fboard%2F1&k=v$'

out="$(check_status HEAD /app/ 200)"
check_header "/app/" "$out" '^Cache-Control: no-cache$'
check_header "/app/" "$out" 'wasm-unsafe-eval'
check_header "/app/" "$out" "script-src 'self' 'wasm-unsafe-eval' https://clerk\.vabotham\.com https://challenges\.cloudflare\.com https://\*\.protect\.clerk\.com"
check_header "/app/" "$out" "connect-src .*https://\*\.protect\.clerk\.com:\*"
check_header "/app/" "$out" "font-src .*https://fonts\.gstatic\.com"
check_header "/app/" "$out" "connect-src .*https://fonts\.gstatic\.com"
check_header "/app/" "$out" "style-src .*'sha256-Hm/tualSbYtFIS/krGDX1T6/lqsNMaVM5uCgDTlC8o4='"
check_header "/app/" "$out" "frame-src .*https://challenges\.cloudflare\.com"

out="$(check_status HEAD /app/some/route 200)"
check_header "/app/some/route" "$out" '^Cache-Control: no-cache$'

out="$(check_status HEAD /app/vabothamWeb.js 200)"
check_header "/app/vabothamWeb.js" "$out" '^Cache-Control: no-cache$'

out="$(check_status HEAD /app/web-runtime.js 200)"
check_header "/app/web-runtime.js" "$out" '^Cache-Control: no-cache$'

out="$(check_status HEAD /app/brand/vabotham_icon_rounded.svg 200)"
check_header "/app/brand/vabotham_icon_rounded.svg" "$out" '^Cache-Control: public, max-age=86400$'

# Compose .cvr files are unhashed and addressed by byte offset; never long-cache them.
out="$(check_status HEAD /app/composeResources/com.vabotham.shared.resources/values/strings.commonMain.cvr 200)"
check_header "/app/composeResources/.../strings.commonMain.cvr" "$out" '^Cache-Control: no-cache$'
out="$(check_status HEAD '/app/composeResources/com.vabotham.shared.resources/values/strings.commonMain.cvr?v=smoke' 200)"
check_header "/app/composeResources/.../strings.commonMain.cvr?v=smoke" "$out" '^Cache-Control: no-cache$'

wasm_checked=0
for w in /srv/webapp/*.wasm; do
    [ -f "$w" ] || continue
    wpath="/app/$(basename "$w")"
    out="$(check_status HEAD "$wpath" 200)"
    check_header "$wpath" "$out" '^Cache-Control: public, max-age=31536000, immutable$'
    wasm_checked=1
done
if [ "$wasm_checked" -ne 1 ]; then
    printf 'FAIL expected at least one /srv/webapp/*.wasm file\n' >&2
    exit 1
fi

out="$(check_status HEAD /app/missing.wasm 404)"
check_header "/app/missing.wasm" "$out" '^Cache-Control: no-cache$'
check_header "/app/missing.wasm" "$out" "connect-src 'none'"
if printf '%s\n' "$out" | grep -iq 'immutable'; then
    printf 'FAIL /app/missing.wasm must not be immutable\n%s\n' "$out" >&2
    exit 1
fi

out="$(check_status HEAD / 200)"
check_header "/" "$out" "connect-src 'none'"
check_header "/" "$out" '^Cache-Control: no-cache$'

for site_meta in /favicon.ico /favicon.png /site.webmanifest /robots.txt /sitemap.xml /assets/css/site.css /assets/js/site.js /assets/js/theme-init.js; do
    out="$(check_status HEAD "$site_meta" 200)"
    check_header "$site_meta" "$out" '^Cache-Control: no-cache$'
done

out="$(check_status HEAD /assets/brand/vabotham_icon_rounded.svg 200)"
check_header "/assets/brand/vabotham_icon_rounded.svg" "$out" '^Cache-Control: public, max-age=86400$'

for legal in /privacy /terms /delete-account /download; do
    out="$(check_status HEAD "$legal" 200)"
    check_header "$legal" "$out" '^Cache-Control: no-cache$'
done

out="$(check_status HEAD /vabotham-minisign.pub 200)"
check_header "/vabotham-minisign.pub" "$out" '^Cache-Control: no-cache$'

printf 'CADDY SMOKE OK\n'
