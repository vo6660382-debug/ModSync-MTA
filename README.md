# ModSync MTA

Launcher Android para **MTA:SA (Multi Theft Auto) no mobile**, escrito em **Kotlin + Jetpack Compose**.
Ele encontra servidores públicos, mostra os protocolos corretos (`mtasa://`, HTTP e ASE), abre o
cliente MTA e baixa os mods do servidor **com barra de progresso**.

![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![minSdk](https://img.shields.io/badge/minSdk-24-3DDC84?logo=android&logoColor=white)

## O que o app faz

| Recurso | Detalhe |
|---|---|
| Buscar servidores | Lê a lista pública oficial (community.multitheftauto.com), filtrável por nome/IP |
| Endereço manual | Campo de IP/host e porta, com validação |
| Consulta do servidor | Protocolo **ASE** (UDP, porta +123) → nome, jogadores, versão, gamemode, mapa e senha |
| Protocolos | Mostra `mtasa://ip:porta`, HTTP de recursos (`+2`) e ASE (`+123`) |
| Abrir no jogo | Dispara a URI `mtasa://ip:porta` (cliente MTA:SA Mobile) ou copia o endereço |
| Mods | Lê `/mods/manifest.json`, seleciona arquivos e baixa com progresso, velocidade e ETA |
| Download | Retomada via HTTP `Range` + `.part`, cancelamento imediato, pula arquivos já completos |
| Segurança | Validação de host/porta e bloqueio de *path traversal* nos nomes de arquivo |

## Portas do MTA:SA

O servidor MTA deriva as portas a partir da porta principal (padrão `22003`):

| Uso | Porta | Protocolo |
|---|---|---|
| Jogo (`mtasa://ip:porta`) | 22003 | UDP |
| Servidor HTTP de recursos | 22005 | TCP |
| Consulta ASE | 22126 | UDP |

O app assume esses deslocamentos, mas você pode digitar qualquer porta (ex.: servidores em
`22000`, `22110`). O manifesto de mods é procurado primeiro na porta HTTP (`+2`) e depois na
porta informada.

## Abrir no Android Studio

1. **File → Open** e selecione a pasta do projeto.
2. Aguarde o *Gradle Sync* (JDK 17+; AGP 8.5.2 / Gradle 8.7).
3. Rode no emulador ou no celular com **Run ▶**.

Pelo terminal:

```bash
./gradlew assembleDebug        # APK em app/build/outputs/apk/debug/
./gradlew installDebug         # instala no dispositivo conectado
./gradlew testDebugUnitTest    # testes unitários
```

## Como usar

1. Abra o app e toque no ícone 🌐 (ou em **Servidores**) para carregar a lista pública.
2. Toque em um servidor — o app preenche IP/porta e consulta os detalhes via ASE.
3. Toque em **Abrir no MTA** para entrar no jogo, ou em **Copiar** para colar no cliente.
4. Se o servidor publicar o manifesto de mods, selecione os arquivos e toque em **Baixar**.

Os downloads vão para `Android/data/com.modsync.app/files/mods/`.

## Lista de servidores

Fonte: `https://community.multitheftauto.com/index.php?p=servers`, que publica um bloco
`schema.org` (`application/ld+json`) com nome, jogadores online e endereço de cada servidor.
O parser lê esse bloco e, se ele mudar, cai num fallback por expressão regular.

## Protocolo de mods (complemento)

Servidores MTA não expõem os arquivos de recursos por HTTP aberto, então o app usa um manifesto
companheiro — útil para distribuir mods/patches que o servidor queira entregar fora do jogo:

```
GET http://<ip>:<porta+2>/mods/manifest.json
```

```json
{
  "server": "Meu Servidor MTA",
  "version": "1.20.1",
  "mods": [
    { "name": "hud", "file": "hud-pack.zip", "size": 2097152 },
    { "name": "skins", "url": "/mods/skins.zip", "size": 5242880 }
  ]
}
```

| Campo  | Obrigatório | Descrição                                                        |
|--------|-------------|------------------------------------------------------------------|
| `name` | não         | Nome exibido; se vazio, usa `file`.                              |
| `file` | sim*        | Nome do arquivo. Sem `url`, é resolvido para `/mods/<file>`.     |
| `url`  | não         | Caminho relativo ou URL absoluta.                                |
| `size` | não         | Tamanho em bytes — barra determinística e "já baixado".          |
| `sha1` | não         | Reservado para verificação de integridade.                       |

Também aceita texto puro (uma linha por arquivo: `nome.jar` ou `Nome|nome.jar`) e responde
com `Accept-Ranges: bytes` para a retomada funcionar.

### Servidor de teste

```bash
cd server
python3 serve.py --port 8080
```

O script gera `.jar` de exemplo e implementa `Range`. Para apontar o app a ele, informe a porta
`8078` (o app soma 2 para achar o HTTP) — ou edite `ServerConfig` para usar a porta direta.

## Estrutura

```
app/src/main/java/com/modsync/app/
├── MainActivity.kt
├── data/
│   ├── MtaProtocol.kt        # mtasa://, portas +2 e +123
│   ├── MtaServer.kt          # modelos de servidor e detalhes
│   ├── MtaQuery.kt           # consulta ASE (UDP) + parser
│   ├── MtaServerDirectory.kt # lista pública (JSON-LD + fallback)
│   ├── ServerConfig.kt       # IP/porta, validação, manifesto e persistência
│   ├── ManifestParser.kt     # JSON/texto, URLs relativas, path traversal
│   ├── ModDownloader.kt      # OkHttp + Range + progresso + cancelamento
│   └── ModModels.kt
└── ui/
    ├── MainScreen.kt         # Compose Material 3 + bottom sheet de servidores
    ├── MainViewModel.kt      # estado, conexão, lista e downloads
    ├── MtaLauncher.kt        # intent mtasa:// e clipboard
    ├── UiState.kt
    └── theme/Theme.kt
server/                       # servidor de manifesto de teste (Python, com Range)
```

## Stack

Kotlin 2.0.21 · Compose BOM 2024.09.03 · Material 3 · OkHttp 4.12 ·
Coroutines · ViewModel/StateFlow · AGP 8.5.2 · Gradle 8.7 · minSdk 24 / targetSdk 34.
