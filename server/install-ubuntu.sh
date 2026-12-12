#!/usr/bin/env bash
# shellcheck disable=SC2154  # le risposte alle domande le assegna ask() con printf -v
# Installer unico del server di Horizon Account per Ubuntu Server (22.04 o successivo) e Debian 12+.
#
#   sudo bash install-ubuntu.sh            (dalla cartella server/ del repo Horizon-Workspace)
#   curl -fsSL https://raw.githubusercontent.com/HorizonDEV-sbx/Horizon-Workspace/main/server/install-ubuntu.sh | sudo bash
#
# Fa tutto da solo: Python, server come servizio di sistema, HTTPS con Caddy (certificato gratuito),
# aggiornamento del nome DuckDNS, email di recupero, firewall. Lo puoi rilanciare quando vuoi per
# aggiornare il server o cambiare le scelte: il database degli account resta.
#
# Opzioni (senza opzioni fa le domande):
#   --domain NOME         usa Internet con HTTPS su NOME (es. horizon-tuonome.duckdns.org)
#   --lan                 solo rete di casa, senza HTTPS (porta 8080)
#   --duckdns-token T     token di DuckDNS per tenere aggiornato il nome
#   --no-mail             non chiedere le email (lascia com'è quello che c'è già)
#   --source FILE         usa questo horizon_account.py invece di quello accanto o di GitHub
set -euo pipefail

INSTALLER_VERSION=1.0
REPO_RAW="https://raw.githubusercontent.com/HorizonDEV-sbx/Horizon-Workspace/main/server"
APP_DIR=/opt/horizon-account
ETC_DIR=/etc/horizon-account
PORT=8080

MODE="" DOMAIN="" DUCK_TOKEN="" ASK_MAIL=1 SOURCE=""
while [ $# -gt 0 ]; do
    case "$1" in
        --domain) MODE=web; DOMAIN="${2:-}"; shift ;;
        --lan) MODE=lan ;;
        --duckdns-token) DUCK_TOKEN="${2:-}"; shift ;;
        --no-mail) ASK_MAIL=0 ;;
        --source) SOURCE="${2:-}"; shift ;;
        -h|--help) sed -n '3,17p' "$0"; exit 0 ;;
        *) echo "Opzione sconosciuta: $1 (usa --help)" >&2; exit 2 ;;
    esac
    shift
done

say()  { printf '\n\033[1;36m==> %s\033[0m\n' "$*"; }
ok()   { printf '\033[1;32m  ✓ %s\033[0m\n' "$*"; }
warn() { printf '\033[1;33m  ! %s\033[0m\n' "$*"; }
die()  { printf '\033[1;31mErrore: %s\033[0m\n' "$*" >&2; exit 1; }

# Le domande arrivano dalla tastiera anche quando lo script è passato con "curl | sudo bash".
if [ -t 0 ]; then TTY=/dev/stdin; elif [ -r /dev/tty ] && (: </dev/tty) 2>/dev/null; then TTY=/dev/tty; else TTY=""; fi
ask() {  # ask VARIABILE "domanda" [predefinito]
    local __v="$1" __q="$2" __d="${3:-}" __a=""
    [ -n "$TTY" ] || die "servono risposte da tastiera: rilancia con le opzioni (--help)"
    if [ -n "$__d" ]; then printf '%s [%s]: ' "$__q" "$__d"; else printf '%s: ' "$__q"; fi
    IFS= read -r __a <"$TTY" || true
    printf -v "$__v" '%s' "${__a:-$__d}"
}
ask_secret() {
    local __v="$1" __q="$2" __a=""
    [ -n "$TTY" ] || die "servono risposte da tastiera: rilancia con le opzioni (--help)"
    printf '%s: ' "$__q"
    IFS= read -rs __a <"$TTY" || true
    echo
    printf -v "$__v" '%s' "$__a"
}
yes_no() {  # yes_no "domanda" s|n  → vero se sì
    local a
    ask a "$1 (s/n)" "$2"
    case "$a" in s|S|si|SI|sì|Sì|y|Y|yes) return 0 ;; *) return 1 ;; esac
}

[ "$(id -u)" -eq 0 ] || die "lancialo con sudo: sudo bash $0"
command -v apt-get >/dev/null || die "serve Ubuntu o Debian (apt-get non trovato)"
command -v systemctl >/dev/null && [ -d /run/systemd/system ] || die "serve un sistema con systemd"

echo "Installer del server di Horizon Account $INSTALLER_VERSION"

# ---------------------------------------------------------------- scelte
if [ -z "$MODE" ]; then
    echo
    echo "Come lo userai?"
    echo "  1) Da Internet, anche fuori casa, con HTTPS (serve un nome, es. gratuito su duckdns.org,"
    echo "     e le porte 80 e 443 aperte sul router verso questo server)"
    echo "  2) Solo nella rete di casa, senza HTTPS (per provare)"
    ask choice "Scelta" 1
    case "$choice" in 2) MODE=lan ;; *) MODE=web ;; esac
fi
if [ "$MODE" = web ]; then
    while [ -z "$DOMAIN" ]; do ask DOMAIN "Nome del server (es. horizon-tuonome.duckdns.org)"; done
    DOMAIN="${DOMAIN#https://}"; DOMAIN="${DOMAIN#http://}"; DOMAIN="${DOMAIN%%/*}"
    DOMAIN="$(printf '%s' "$DOMAIN" | tr 'A-Z' 'a-z')"
    grep -Eq '^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$' <<<"$DOMAIN" \
        || die "nome non valido: $DOMAIN"
    if [ -z "$DUCK_TOKEN" ] && [ "${DOMAIN%.duckdns.org}" != "$DOMAIN" ] && [ -n "$TTY" ] \
        && [ ! -f "$ETC_DIR/duckdns.env" ]; then
        echo "Il token di DuckDNS (in alto nella pagina di duckdns.org) serve a tenere aggiornato il nome"
        echo "quando cambia l'indirizzo di casa. Lascia vuoto per saltare."
        ask_secret DUCK_TOKEN "Token DuckDNS"
    fi
fi

# ---------------------------------------------------------------- pacchetti
say "Installo i pacchetti"
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq python3 curl ca-certificates >/dev/null
ok "python3 $(python3 -c 'import sys; print("%d.%d" % sys.version_info[:2])')"
if [ "$MODE" = web ] && ! command -v caddy >/dev/null; then
    if ! apt-get install -y -qq caddy >/dev/null 2>&1; then
        warn "caddy non è nei repository di sistema: aggiungo quello ufficiale di Caddy"
        apt-get install -y -qq gnupg debian-keyring debian-archive-keyring apt-transport-https >/dev/null
        curl -1sLf https://dl.cloudsmith.io/public/caddy/stable/gpg.key \
            | gpg --dearmor --yes -o /usr/share/keyrings/caddy-stable-archive-keyring.gpg
        curl -1sLf https://dl.cloudsmith.io/public/caddy/stable/debian.deb.txt \
            >/etc/apt/sources.list.d/caddy-stable.list
        apt-get update -qq
        apt-get install -y -qq caddy >/dev/null
    fi
fi
[ "$MODE" = web ] && ok "$(caddy version 2>/dev/null | cut -d' ' -f1 | sed 's/^/caddy /')"

# ---------------------------------------------------------------- server
say "Installo il server"
here="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")" 2>/dev/null && pwd || true)"
tmp="$(mktemp)"
trap 'rm -f "$tmp"' EXIT
if [ -n "$SOURCE" ]; then
    cp "$SOURCE" "$tmp"
elif [ -n "$here" ] && [ -f "$here/horizon_account.py" ]; then
    cp "$here/horizon_account.py" "$tmp"
else
    curl -fsSL "$REPO_RAW/horizon_account.py" -o "$tmp" || die "non riesco a scaricare horizon_account.py da GitHub"
fi
python3 -m py_compile "$tmp" 2>/dev/null || die "horizon_account.py non è valido"
grep -q 'app": "horizon-account"' "$tmp" || die "il file scaricato non è il server di Horizon Account"
install -d -m 755 "$APP_DIR" "$ETC_DIR"
install -m 644 "$tmp" "$APP_DIR/horizon_account.py"
ver="$(sed -n 's/^VERSION = "\(.*\)"/\1/p' "$APP_DIR/horizon_account.py")"
ok "server $ver in $APP_DIR"

if [ "$MODE" = web ]; then HOST=127.0.0.1; PROXY=1; else HOST=0.0.0.0; PROXY=0; fi
cat >/etc/systemd/system/horizon-account.service <<EOF
# Scritto da install-ubuntu.sh: per cambiarlo rilancia l'installer.
[Unit]
Description=Horizon Account
After=network-online.target
Wants=network-online.target

[Service]
DynamicUser=yes
StateDirectory=horizon-account
Environment=HORIZON_ACCOUNT_DB=/var/lib/horizon-account/horizon-account.db
Environment=HORIZON_ACCOUNT_HOST=$HOST
Environment=HORIZON_ACCOUNT_PORT=$PORT
Environment=HORIZON_ACCOUNT_TRUST_PROXY=$PROXY
EnvironmentFile=-$ETC_DIR/mail.env
ExecStart=/usr/bin/python3 -u $APP_DIR/horizon_account.py
Restart=on-failure
NoNewPrivileges=yes
ProtectSystem=strict
ProtectHome=yes
PrivateTmp=yes

[Install]
WantedBy=multi-user.target
EOF

# ---------------------------------------------------------------- email
if [ "$ASK_MAIL" = 1 ] && [ -n "$TTY" ]; then
    say "Email di recupero"
    echo "Servono per la nuova password dell'account e per recuperare la Cassaforte."
    echo "Senza email l'account funziona lo stesso, ma il recupero via email resta spento."
    want=n; [ -f "$ETC_DIR/mail.env" ] && echo "Le email sono già configurate."
    if yes_no "Vuoi (ri)configurare le email adesso?" "$want"; then
        ask m_host "Server SMTP (es. smtp.gmail.com)"
        ask m_port "Porta" 587
        m_tls_def=starttls; [ "$m_port" = 465 ] && m_tls_def=ssl
        ask m_tls "Sicurezza: starttls, ssl o none" "$m_tls_def"
        ask m_user "Utente (di solito l'indirizzo email)"
        ask_secret m_pass "Password della casella (per Gmail: una password per le app)"
        ask m_from "Mittente" "Horizon Account <$m_user>"
        umask 077
        {
            echo "# Email di Horizon Account (scritto da install-ubuntu.sh)"
            printf 'HORIZON_ACCOUNT_SMTP_HOST=%s\n' "$m_host"
            printf 'HORIZON_ACCOUNT_SMTP_PORT=%s\n' "$m_port"
            printf 'HORIZON_ACCOUNT_SMTP_TLS=%s\n' "$m_tls"
            printf 'HORIZON_ACCOUNT_SMTP_USER=%s\n' "$m_user"
            printf 'HORIZON_ACCOUNT_SMTP_PASSWORD=%s\n' "$m_pass"
            printf 'HORIZON_ACCOUNT_SMTP_FROM=%s\n' "$m_from"
        } >"$ETC_DIR/mail.env"
        umask 022
        chmod 600 "$ETC_DIR/mail.env"
        ok "email salvate in $ETC_DIR/mail.env (solo root può leggerlo)"
    fi
fi

systemctl daemon-reload
systemctl enable horizon-account >/dev/null 2>&1
systemctl restart horizon-account
for _ in $(seq 1 20); do
    curl -fsS "http://127.0.0.1:$PORT/v1/health" >/dev/null 2>&1 && break
    sleep 0.5
done
health="$(curl -fsS "http://127.0.0.1:$PORT/v1/health" 2>/dev/null)" \
    || { journalctl -u horizon-account -n 20 --no-pager; die "il server non risponde"; }
ok "server acceso: $health"

# ---------------------------------------------------------------- DuckDNS
if [ -n "$DUCK_TOKEN" ]; then
    say "DuckDNS"
    sub="${DOMAIN%.duckdns.org}"
    umask 077
    printf 'DUCKDNS_DOMAIN=%s\nDUCKDNS_TOKEN=%s\n' "$sub" "$DUCK_TOKEN" >"$ETC_DIR/duckdns.env"
    umask 022
    cat >/usr/local/sbin/horizon-duckdns <<'EOF'
#!/bin/sh
# Aggiorna il nome DuckDNS con l'indirizzo pubblico attuale (scritto da install-ubuntu.sh).
. /etc/horizon-account/duckdns.env
r="$(printf 'url = "https://www.duckdns.org/update?domains=%s&token=%s"\n' "$DUCKDNS_DOMAIN" "$DUCKDNS_TOKEN" \
    | curl -fsS -K -)"
[ "$r" = OK ] || { echo "DuckDNS ha risposto: $r" >&2; exit 1; }
EOF
    chmod 755 /usr/local/sbin/horizon-duckdns
    cat >/etc/systemd/system/horizon-duckdns.service <<'EOF'
[Unit]
Description=Aggiorna il nome DuckDNS di Horizon Account
After=network-online.target
Wants=network-online.target

[Service]
Type=oneshot
ExecStart=/usr/local/sbin/horizon-duckdns
EOF
    cat >/etc/systemd/system/horizon-duckdns.timer <<'EOF'
[Unit]
Description=Aggiorna il nome DuckDNS ogni 5 minuti

[Timer]
OnBootSec=30s
OnUnitActiveSec=5min

[Install]
WantedBy=timers.target
EOF
    systemctl daemon-reload
    if /usr/local/sbin/horizon-duckdns; then ok "nome $DOMAIN aggiornato"; else warn "DuckDNS non ha accettato il token: controllalo"; fi
    systemctl enable --now horizon-duckdns.timer >/dev/null 2>&1
    ok "aggiornamento automatico ogni 5 minuti"
fi

# ---------------------------------------------------------------- Caddy e firewall
if [ "$MODE" = web ]; then
    say "HTTPS con Caddy"
    cf=/etc/caddy/Caddyfile
    if [ -f "$cf" ] && ! grep -q 'scritto da install-ubuntu.sh' "$cf"; then
        cp "$cf" "$cf.prima-di-horizon"
        warn "il Caddyfile che c'era è salvato in $cf.prima-di-horizon"
    fi
    cat >"$cf" <<EOF
# Horizon Account (scritto da install-ubuntu.sh)
$DOMAIN {
	reverse_proxy 127.0.0.1:$PORT
}
EOF
    caddy validate --config "$cf" --adapter caddyfile >/dev/null 2>&1 || die "Caddyfile non valido"
    systemctl enable caddy >/dev/null 2>&1
    systemctl restart caddy || { journalctl -u caddy -n 20 --no-pager; die "Caddy non parte"; }
    ok "Caddy risponde per $DOMAIN"
fi

if command -v ufw >/dev/null && grep -q 'Status: active' <<<"$(ufw status 2>/dev/null)"; then
    say "Firewall"
    if [ "$MODE" = web ]; then ufw allow 80,443/tcp >/dev/null; ok "porte 80 e 443 aperte"
    else ufw allow "$PORT/tcp" >/dev/null; ok "porta $PORT aperta"; fi
fi

# ---------------------------------------------------------------- controllo finale
if [ "$MODE" = web ]; then
    say "Controllo da Internet (fino a un minuto: Caddy chiede il certificato)"
    reached=0
    for _ in $(seq 1 12); do
        if curl -fsS --max-time 5 "https://$DOMAIN/v1/health" >/dev/null 2>&1; then reached=1; break; fi
        sleep 5
    done
    if [ "$reached" = 1 ]; then
        ok "https://$DOMAIN risponde con un certificato valido"
    else
        warn "https://$DOMAIN non risponde ancora. Di solito è uno di questi:"
        pub="$(curl -fsS --max-time 5 https://api.ipify.org 2>/dev/null || true)"
        dns="$(getent ahostsv4 "$DOMAIN" 2>/dev/null | awk 'NR==1{print $1}' || true)"
        echo "    - il nome punta a: ${dns:-nessun indirizzo}; l'indirizzo pubblico di casa è: ${pub:-sconosciuto}"
        [ -n "$pub" ] && [ -n "$dns" ] && [ "$pub" != "$dns" ] && echo "      → non coincidono: aggiorna il nome (DuckDNS) e aspetta qualche minuto"
        echo "    - sul router le porte TCP 80 e 443 devono andare a questo server ($(hostname -I | awk '{print $1}'))"
        echo "    - se il router ha un indirizzo diverso da quello pubblico l'operatore usa la CGNAT:"
        echo "      le porte non si possono aprire (chiedi un IP pubblico all'operatore)"
        echo "    Dettagli: journalctl -u caddy -n 30 --no-pager   (poi rilancia questo installer)"
    fi
    URL="https://$DOMAIN"
else
    URL="http://$(hostname -I | awk '{print $1}'):$PORT"
fi

say "Fatto"
echo "Indirizzo da scrivere sui PC (Impostazioni → Sistema → Horizon Account) e nelle app:"
printf '\n    \033[1m%s\033[0m\n\n' "$URL"
echo "Stato del server:   systemctl status horizon-account"
echo "Registro:           journalctl -u horizon-account -f"
echo "Database:           /var/lib/horizon-account/ (fanne una copia ogni tanto)"
echo "Aggiornare:         rilancia questo installer"
