#!/usr/bin/env bash
set -euo pipefail
umask 077

root=$(cd "$(dirname "$0")/.." && pwd)
state="$root/deploy/compose/.local"
mkdir -p "$state"
secrets=(OWNER_PASSWORD RUNTIME_PASSWORD CATALOG_PASSWORD IDENTITY_PASSWORD APPROVAL_PASSWORD
    REGISTRATION_PASSWORD EVENTS_PASSWORD INBOX_PASSWORD MAINTENANCE_PASSWORD
    ACCOUNTS_PASSWORD SESSION_TOKEN APPROVAL_TOKEN REGISTRATION_TOKEN EVENTS_TOKEN INBOX_TOKEN
    MAINTENANCE_TOKEN ACCOUNTS_TOKEN AUTH_PASSWORD AUTH_TOKEN RATE_PASSWORD RATE_TOKEN AUDIT_PASSWORD AUDIT_TOKEN CRON_SECRET)

demo_env_ready() {
    [[ -s "$state/demo.env" ]] || return 1
    for key in "${secrets[@]}"; do
        grep -q "^DEMO_${key}=" "$state/demo.env" || return 1
    done
}

if ! demo_env_ready || [[ ! -s "$state/ca.crt" || ! -s "$state/server.crt" || ! -s "$state/server.key" ]]; then
    lock="$state/setup.lock"
    if ! mkdir "$lock"; then
        printf 'Another demo setup is using %s. Retry after it finishes.\n' "$state" >&2
        exit 1
    fi
    scratch=$(mktemp -d "$state/setup.XXXXXX")
    trap 'rm -rf "$scratch"; rmdir "$lock"' EXIT
    if [[ ! -s "$state/demo.env" ]]; then
        printf 'DEMO_PROJECT_NAME=terrapin-spring-demo-%s\n' "$(openssl rand -hex 4)" > "$scratch/demo.env"
        value=$(openssl rand -hex 16)
        printf 'DEMO_COORDINATOR_PASSWORD=Demo1%s\n' "$value" >> "$scratch/demo.env"
    else
        cat "$state/demo.env" > "$scratch/demo.env"
    fi
    for key in "${secrets[@]}"; do
        if ! grep -q "^DEMO_${key}=" "$scratch/demo.env"; then
            value=$(openssl rand -hex 32)
            printf 'DEMO_%s=%s\n' "$key" "$value" >> "$scratch/demo.env"
        fi
    done
    mv "$scratch/demo.env" "$state/demo.env"

    if [[ ! -s "$state/ca.crt" || ! -s "$state/server.crt" || ! -s "$state/server.key" ]]; then
        openssl req -x509 -newkey rsa:2048 -nodes -sha256 -days 365 -subj '/CN=Terrapin local demo CA' \
            -addext 'basicConstraints=critical,CA:TRUE,pathlen:0' -addext 'keyUsage=critical,keyCertSign,cRLSign' \
            -keyout "$scratch/ca.key" -out "$scratch/ca.crt" 2>"$scratch/openssl.log" || { cat "$scratch/openssl.log" >&2; exit 1; }
        openssl req -new -newkey rsa:2048 -nodes -subj '/CN=localhost' -keyout "$scratch/server.key" \
            -out "$scratch/server.csr" 2>"$scratch/openssl.log" || { cat "$scratch/openssl.log" >&2; exit 1; }
        cat > "$scratch/extensions" <<'EOF'
basicConstraints=critical,CA:FALSE
keyUsage=critical,digitalSignature,keyEncipherment
extendedKeyUsage=serverAuth
subjectAltName=DNS:localhost,DNS:nginx,IP:127.0.0.1
EOF
        openssl x509 -req -in "$scratch/server.csr" -CA "$scratch/ca.crt" -CAkey "$scratch/ca.key" \
            -CAcreateserial -out "$scratch/server.crt" -days 365 -sha256 -extfile "$scratch/extensions" 2>"$scratch/openssl.log" \
            || { cat "$scratch/openssl.log" >&2; exit 1; }
        chmod 644 "$scratch/ca.crt"
        mv "$scratch/ca.crt" "$scratch/server.crt" "$scratch/server.key" "$state/"
    fi
    rm -rf "$scratch"
    rmdir "$lock"
    trap - EXIT
fi

compose=(docker compose --env-file "$state/demo.env" -f "$root/compose.demo.yml")
case "${1:-}" in
    cleanup)
        "${compose[@]}" exec -T frontend node --input-type=module -e '
          const response = await fetch("http://127.0.0.1:3000/api/cron/cleanup", {
            headers: { Authorization: "Bearer " + process.env.CRON_SECRET }
          })
          if (!response.ok) throw new Error("Local cleanup returned HTTP " + response.status)
          console.log(JSON.stringify(await response.json()))
        '
        ;;
    login)
        printf 'Local demo email  coordinator-demo@umd.edu\n'
        awk -F= '$1 == "DEMO_COORDINATOR_PASSWORD" {print "Local demo password  " $2}' "$state/demo.env"
        ;;
    verify)
        ca="$state/ca.crt"
        url=https://localhost:8443
        curl --fail --silent --show-error --max-time 12 --cacert "$ca" "$url/api/health"
        printf '\n'
        registration_status() {
            curl --silent --show-error --max-time 12 --cacert "$ca" --output /dev/null \
                --write-out '%{http_code}' --request POST --header "Origin: $1" \
                "$url/api/events/1/registrations"
        }
        if [[ "$(registration_status "$url")" != 401 || "$(registration_status 'https://untrusted.invalid')" != 403 ]]; then
            printf 'Expected REST registration to require a session and reject foreign origins\n' >&2
            exit 1
        fi
        printf 'REST registration passed origin and anonymous-access checks\n'
        upstream() {
            curl --fail --silent --show-error --max-time 12 --cacert "$ca" -D - -o /dev/null "$url/_demo/spring-ready" \
                | awk 'tolower($1) == "x-cems-demo-upstream:" {gsub(/\r/, ""); print $NF}'
        }
        upstreams() {
            for attempt in {1..4}; do upstream || return 1; done
        }
        responses=$(upstreams)
        peers=$(sort -u <<< "$responses")
        if [[ $(grep -c ':8080$' <<< "$peers") -ne 2 ]]; then
            printf 'Expected two healthy Spring upstreams, received %s\n' "$peers" >&2
            exit 1
        fi
        printf 'Two Spring instances served requests\n%s\n' "$peers"
        trap '"${compose[@]}" start spring-one >/dev/null' EXIT
        "${compose[@]}" stop spring-one
        responses=$(upstreams)
        remaining=$(sort -u <<< "$responses")
        grep -Fxq "$remaining" <<< "$peers"
        [[ "$remaining" != *$'\n'* ]]
        printf 'Four Spring readiness requests passed with spring-one stopped\n%s\n' "$remaining"
        "${compose[@]}" start --wait --wait-timeout 90 spring-one
        trap - EXIT
        for attempt in {1..6}; do
            responses=$(upstreams)
            recovered=$(sort -u <<< "$responses")
            if [[ "$recovered" == "$peers" ]]; then
                printf 'Both Spring instances are serving requests again\n'
                exit 0
            fi
            sleep 1
        done
        printf 'The restarted Spring instance did not rejoin the gateway.\n' >&2
        exit 1
        ;;
    *)
        exec "${compose[@]}" "$@"
        ;;
esac
