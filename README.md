# Horizon Workspace

Comanda il PC con [Horizon OS](https://github.com/HorizonDEV-sbx/Horizon-OS) da **iPhone**, **Apple Watch**,
**telefoni Android** e **orologi Wear OS**: musica e volume, app e giochi Steam, blocco, sospensione,
spegnimento, Horizon Kinect. Le azioni compaiono come pulsanti nell'app, nei **widget** della schermata Home,
nelle **complicazioni** dell'Apple Watch e in Comandi rapidi/Siri, nei **riquadri delle impostazioni rapide**
di Android e nella **Tile** di Wear OS.

| Parte | Dove |
|---|---|
| App iPhone (iOS 17+), widget, app Apple Watch (watchOS 10+), complicazioni | `apple/` (questo repo) |
| App Android (8.0+), widget, riquadri rapidi, app Wear OS (3+) con Tile | `android/` (questo repo), APK nelle [release](https://github.com/HorizonDEV-sbx/Horizon-Workspace/releases) |
| Server di **Horizon Account** (lo ospiti tu) | `server/` (questo repo) |
| Servizio e app del PC (già in Horizon OS dalla 0.3.1) | Horizon-OS `apps/workspace/` |

## Come funziona

- Sul PC l'app **Horizon Workspace** sceglie quali azioni, app e giochi **pubblicare**. Il PC esegue solo
  quelle: mai comandi arbitrari, nemmeno da un dispositivo abbinato.
- **Profili widget**: gruppi di azioni (Musica, Gioco, PC…). Il profilo attivo è quello dei widget e
  dell'orologio; lo cambi dall'iPhone, dal widget, dall'Apple Watch o dal PC. I profili stanno sul PC.
- Due modi per collegare l'iPhone:
  1. **Codice di 6 cifre** (senza account, solo stessa rete): il PC mostra il codice, l'iPhone lo scrive,
     poi approvi l'iPhone sul PC. Le chiavi si ricavano con X25519: la chiave non passa mai in rete.
  2. **Horizon Account**: accedi con lo stesso account su PC e iPhone; i PC compaiono da soli e funzionano
     anche **fuori casa** (le richieste passano dal server). Ogni iPhone dell'account va approvato una volta sul PC.
- Ogni richiesta è firmata (HMAC-SHA256 con ora e nonce): una richiesta copiata o ripetuta viene rifiutata,
  e il server dell'account non può inventare comandi (non conosce le chiavi dei dispositivi abbinati con il
  codice e il PC rifiuta i dispositivi non approvati).
- L'Apple Watch riceve PC e chiavi dall'iPhone. Parla con il PC da solo (Wi-Fi, tramite l'iPhone o Horizon
  Account) e, se non ci riesce, chiede all'iPhone.

## Sul PC

Horizon OS 0.3.1 o successivo: apri **Horizon Workspace** dal menu.

- **Dispositivi** → **Abbina un dispositivo**: mostra il codice. Quando l'iPhone lo scrive, compare la
  richiesta (anche come notifica): **Consenti**.
- **Azioni pubblicate**: comandi, app installate, giochi Steam. Spegni, riavvia e sospendi chiedono conferma sull'iPhone.
- **Profili widget**: crea, rinomina, ordina; **Rendi attivo**.
- **Horizon Account**: indirizzo del server, email e password.

Il servizio è `horizon-workspace-agent` (utente): `systemctl --user status horizon-workspace-agent`.
Porte usate nella rete locale: TCP 47810 (comandi) e UDP 47811 (ricerca del PC).

## Installare le app su iPhone e Apple Watch

Le app non sono sull'App Store: le compili e le firmi tu con Xcode e il tuo Apple ID.

Serve un Mac con **Xcode 26 o successivo**, iPhone con iOS 17+ e, per l'orologio, Apple Watch con
watchOS 10+ abbinato a quell'iPhone.

1. Scarica questo repo (`git clone https://github.com/HorizonDEV-sbx/Horizon-Workspace`) e apri
   `apple/HorizonWorkspace.xcodeproj`.
2. Apri `apple/Config/Base.xcconfig` e, se vuoi, cambia `HZ_BUNDLE_PREFIX` e `HZ_APP_GROUP` con valori tuoi
   (es. `com.tuonome.horizonworkspace` e `group.com.tuonome.horizonworkspace`): gli identificatori devono
   essere unici in tutto il mondo Apple, e Xcode te lo dice se sono già presi.
3. In Xcode seleziona il progetto → per **ciascuno dei 4 target** (HorizonWorkspace, HorizonWorkspaceWidgets,
   HorizonWorkspaceWatch, HorizonWorkspaceWatchWidgets) apri **Signing & Capabilities** e scegli il tuo
   **Team** (Xcode → Impostazioni → Account per aggiungere l'Apple ID). Lascia "Automatically manage signing".
4. Collega l'iPhone, attiva la **Modalità sviluppatore** se iOS la chiede (Impostazioni → Privacy e sicurezza),
   scegli lo schema **HorizonWorkspace** e il tuo iPhone come destinazione, premi **Run** (⌘R).
   L'app per Apple Watch viene installata insieme (sull'orologio: app Watch dell'iPhone → Horizon Workspace → Installa,
   se non compare da sola). La prima volta sull'iPhone: Impostazioni → Generali → VPN e gestione dispositivi → fidati del tuo profilo.
5. Apri l'app: **PC** → **Aggiungi un PC con il codice**, oppure **Accedi a Horizon Account**. Consenti la
   ricerca nella rete locale quando iOS la chiede.
6. Widget: tieni premuto sulla schermata Home (o di blocco) → **Modifica** → **Aggiungi widget** → Horizon
   Workspace. **Profilo** mostra le azioni del profilo (vuoto = profilo attivo); **Azione** un solo pulsante.
   Sull'Apple Watch: tieni premuto il quadrante → **Modifica** → complicazioni → Horizon Workspace.

**Account Apple gratuito o a pagamento?** Con l'Apple ID gratuito le app scadono dopo **7 giorni** (si
rinnovano ripetendo il punto 4) e Apple permette pochi identificatori a settimana: questo progetto ne usa 4
più un App Group. Alcuni account gratuiti non possono usare gli **App Group**: in quel caso l'app funziona
ma i widget e le complicazioni restano vuoti. Con l'Apple Developer Program (a pagamento) la firma dura un anno.

## Installare le app su Android e Wear OS

Scarica dalle [release](https://github.com/HorizonDEV-sbx/Horizon-Workspace/releases):

- `HorizonWorkspace-VERSIONE.apk` per il telefono (Android 8.0 o successivo). Aprilo sul telefono e consenti
  l'installazione da quella fonte quando Android lo chiede.
- `HorizonWorkspace-Wear-VERSIONE.apk` per l'orologio (Wear OS 3 o successivo, abbinato al telefono). Gli
  orologi non installano APK dal browser: attiva **Opzioni sviluppatore → Debug ADB** (o Debug Wi-Fi)
  sull'orologio e dal computer `adb install HorizonWorkspace-Wear-VERSIONE.apk`.

Le due app sono firmate con la stessa chiave degli altri APK di Horizon (Horizon Kinect): gli aggiornamenti
si installano sopra la versione precedente.

Sul telefono: scheda **PC** → **Aggiungi un PC con il codice** (il PC compare da solo se è nella stessa rete),
oppure accedi con **Horizon Account**. Poi:

- **Widget**: tieni premuto sulla schermata Home → Widget → Horizon Workspace. *Profilo* mostra le azioni del
  profilo attivo (tocca il nome per passare al profilo successivo); *Azione* è un solo pulsante, scelto quando
  lo aggiungi.
- **Riquadri rapidi**: scheda PC → Riquadri rapidi: scegli l'azione dei tre riquadri «Horizon» e premi
  **Aggiungi** (Android 13+), oppure modifica la tendina e trascinali.
- **Wear OS**: l'orologio riceve PC e chiavi dal telefono (serve Google Play Services, come per tutte le app
  Wear OS). Prova a parlare con il PC da solo (Wi-Fi o Horizon Account) e, se non ci riesce, chiede al
  telefono. La **Tile** mostra le prime 4 azioni del profilo attivo.

Per compilarle da te vedi [android/README.md](android/README.md).

## Server di Horizon Account

Un solo file Python (`server/horizon_account.py`), nessuna dipendenza, database SQLite. Deve essere sempre
acceso; per i comandi da fuori casa deve essere raggiungibile da Internet **in HTTPS**.

**Installer unico per Ubuntu Server / Debian** (il modo più semplice): fa le domande e installa tutto, cioè
il server come servizio, l'HTTPS con Caddy, l'aggiornamento del nome DuckDNS, le email di recupero e il firewall.
Puoi rilanciarlo per aggiornare il server o cambiare le scelte; gli account restano.

```bash
curl -fsSL https://raw.githubusercontent.com/HorizonDEV-sbx/Horizon-Workspace/main/server/install-ubuntu.sh | sudo bash
```

Oppure, dal repo scaricato: `sudo bash server/install-ubuntu.sh`. Opzioni: `--help`.

**Con Docker e HTTPS automatico** (serve un nome di dominio che punta al server, porte 80 e 443 aperte):

```bash
cd server
nano Caddyfile          # scrivi il tuo dominio al posto di account.esempio.it
docker compose up -d
```

Poi nelle app usa `https://il-tuo-dominio`.

**Senza Docker** (es. un Raspberry Pi o un PC Linux): copia `horizon_account.py` in `/opt/horizon-account/`,
`horizon-account.service` in `/etc/systemd/system/`, poi `sudo systemctl enable --now horizon-account` e
metti davanti un proxy HTTPS (Caddy: `reverse_proxy 127.0.0.1:8080`).

**Solo in casa, per provare**: `python3 server/horizon_account.py --port 8080` e nelle app
`http://INDIRIZZO-DEL-COMPUTER:8080` (le app accettano `http://` solo per indirizzi della rete locale).

**Email** (dalla 0.2.0): per la password dimenticata e il recupero della Cassaforte di Horizon OS il server
manda un codice via email. Copia `server/mail.env.example` in `server/mail.env` (Docker) o
`/etc/horizon-account/mail.env` (systemd) e scrivi i dati della casella SMTP. `mail.env` non va in git.
Senza, tutto il resto funziona ma il recupero via email è spento.

Lo stesso server è l'account di sistema di Horizon OS 0.3.2 (profilo, impostazioni sincronizzate, Kinect,
Cassaforte): vedi `docs/ACCOUNT.md` in Horizon-OS. I database della 0.1.0 si aggiornano da soli all'avvio.

Il database contiene email, nome e foto, password cifrate (PBKDF2-SHA256), dispositivi, cataloghi dei PC,
impostazioni sincronizzate e metà dei segreti di recupero delle Cassaforti: fanne una copia
(`/data/horizon-account.db` nel volume Docker).

## Per sviluppatori

- Prova completa senza iPhone (agente in modalità demo + server + abbinamento, firme, account, inoltro):
  in Horizon-OS `python3 tests/workspace-test.py` (`--keep` lascia acceso tutto per provare i simulatori:
  nell'app aggiungi il PC con l'indirizzo `127.0.0.1:47910`).
- Codice di rete delle app (`apple/Shared/`) provato su macOS contro lo stesso servizio:
  vedi le istruzioni in `apple/tools/client-test/main.swift`.
- Compilare senza firma: `xcodebuild -project apple/HorizonWorkspace.xcodeproj -scheme HorizonWorkspace -destination 'generic/platform=iOS Simulator' build`
- Il progetto Xcode usa cartelle sincronizzate: i file nuovi in `Shared/`, `iOS/`, `iOSWidgets/`, `Watch/`,
  `WatchWidgets/` entrano da soli nei target giusti. `apple/tools/genproj.py` rigenera il progetto.

Protocollo (agente del PC, porta 47810): `GET /v1/info` (libero), `POST /v1/pair` + `GET /v1/pair/<id>`
(abbinamento), e firmati con le intestazioni `X-HW-Device`, `X-HW-Time`, `X-HW-Nonce`, `X-HW-Sig`:
`GET /v1/catalog`, `GET /v1/status`, `POST /v1/run {"action"}`, `PUT /v1/profiles`, `POST /v1/profile {"id"}`.
