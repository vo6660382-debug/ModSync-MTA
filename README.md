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
| Buscar servidores | Lista mestra oficial do MTA (ASE), filtrável por nome/IP |
| Endereço manual | Campo de IP/host e porta, com validação |
| Consulta do servidor | Protocolo **ASE** (UDP, porta +123) → nome, jogadores, versão, gamemode, mapa e senha |
| Protocolos | Mostra `mtasa://ip:porta`, HTTP de recursos (`+2`) e ASE (`+123`) |
| Abrir no jogo | Dispara a URI `mtasa://ip:porta` (cliente MTA:SA Mobile) ou copia o endereço |
| Mods | Lê `/mods/manifest.json`, seleciona arquivos e baixa com progresso, velocidade e ETA |
| Download | Retomada via HTTP `Range` + `.part`, cancelamento imediato e verificação SHA-1 opcional |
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

## Lista mestra de servidores

O app consulta a lista mestra oficial do MTA, no mesmo protocolo usado pelo cliente:

| Ordem | Fonte | Formato |
|---|---|---|
| 1º | `https://master.multitheftauto.com/ase/mta/` | **ASE** binário, versão 2 (big-endian) |
| 2º | `https://mtasa.com/api/` | JSON oficial (reserva, mesma base de dados) |

O protocolo ASE devolve um cabeçalho (`u16 0` + `u16 versão 2` + flags + sequência +
total), um bloco por servidor — IP, porta do jogo e campos conforme as flags (jogadores,
máximo, nome, versão, senha) — e termina com o marcador `0x12345679`. O parser
`AseMasterListParser` valida o marcador, respeita o tamanho de cada bloco e descarta
registros com porta inválida; se o ASE falhar, a lista JSON entra automaticamente.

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
| `name` | não         | Rótulo exibido; não substitui o nome do arquivo salvo.           |
| `file` | sim*        | Nome do arquivo salvo. Sem `url`, é resolvido para `/mods/<file>`. |
| `url`  | não         | Caminho relativo, caminho iniciado por `/` ou URL absoluta. Quando omitido, usa `file`. |
| `size` | não         | Tamanho em bytes — valida o download e identifica arquivos completos. |
| `sha1` | não         | SHA-1 hexadecimal de 40 caracteres, validado após o download e ao reutilizar arquivo. |

Também são aceitos `files` no lugar de `mods`, `filename`/`fileName`, `downloadUrl`/`download_url`,
`sizeBytes`/`size_bytes` e `serverName`. Se o item não informar `file`, o app extrai o nome do
caminho da URL; nomes amigáveis (`name`) permanecem apenas na interface. URLs relativas sem `/`
são resolvidas sob `/mods/`.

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
│   ├── MtaMasterList.kt     # lista mestra oficial (ASE v2 + JSON)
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
