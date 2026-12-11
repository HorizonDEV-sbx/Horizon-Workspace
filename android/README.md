# Horizon Workspace per Android e Wear OS

| Modulo | Cosa |
|---|---|
| `shared/` | protocollo con il PC e con Horizon Account (come `apple/Shared/`): X25519, HKDF, firme HMAC, archivio, ricerca in rete, icone |
| `app/` | app telefono (Jetpack Compose), widget *Profilo* e *Azione* (Glance), tre riquadri delle impostazioni rapide, collegamento con l'orologio |
| `wear/` | app Wear OS (Compose for Wear OS) e Tile |

Telefono e orologio hanno lo stesso id (`org.horizon.workspace`) e la stessa firma: il Data Layer di
Wear OS collega solo app così. Il telefono manda all'orologio PC, chiavi e sessione di Horizon Account
(`/hzw/store`); l'orologio chiede al telefono di eseguire un'azione quando non raggiunge il PC
(`/hzw/run`, `/hzw/profile`).

Le chiavi dei PC stanno nella memoria privata dell'app (`files/store.json`), escluse dai backup.

## Compilare

Serve JDK 17 o successivo e l'Android SDK (piattaforma 36, build-tools 36.1.0).

```
cd android
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties    # se ANDROID_HOME non è impostato
./gradlew assembleRelease
```

Gli APK escono in `app/build/outputs/apk/release/` e `wear/build/outputs/apk/release/`.

Firma: `keys/horizon-tablet.jks` e `keys/horizon-tablet.pass` di Horizon-OS (fuori da git; questo repo è
`workspace/` di Horizon-OS), oppure la cartella indicata da `HORIZON_KEYS`. Senza chiave le build di release
restano senza firma; le build di debug usano la chiave di debug di Android.

## Provare con l'emulatore

`tests/workspace-test.py --keep` di Horizon-OS avvia un agente del PC (porta 47910) e un server di Horizon
Account (porta 18090) di prova. Dall'emulatore il Mac è `10.0.2.2`: nell'app scrivi l'indirizzo
`10.0.2.2:47910` e il server `http://10.0.2.2:18090`. Il codice e l'approvazione si danno con l'API
`/local/...` dell'agente (gettone in `config/horizon-workspace/admin-token` della cartella di prova), come fa il test.
