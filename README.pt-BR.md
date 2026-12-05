<p align="center">
  <img src="docs/icon.png" alt="Ícone DeXisBack" width="128" />
</p>

<h1 align="center">DeXisBack — DeX Clássico na Tela Interna</h1>

<p align="center">
  <strong>Traz de volta a interface autêntica do Samsung DeX Clássico estilo PC (<code>DexSpace</code> + <code>DexTaskbarWindow</code> + <code>dexpanel</code>) diretamente na tela interna do tablet na One UI 9 / Android 17.</strong>
</p>

<p align="center">
  <a href="README.md">English</a> · <a href="README.pt-BR.md"><strong>Português (Brasil)</strong></a> · <a href="docs/ARCHITECTURE.md">Arquitetura Técnica e Guia de Port</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/versão-0.1.0--experimental-orange?style=flat-square" alt="Versão 0.1.0-experimental" />
  <img src="https://img.shields.io/badge/licença-MIT-blue?style=flat-square" alt="Licença MIT" />
  <img src="https://img.shields.io/badge/dispositivo-Galaxy%20Tab%20S10%20FE%20(SM--X520)-387AFF?style=flat-square" alt="Galaxy Tab S10 FE" />
  <img src="https://img.shields.io/badge/One%20UI-9.0%20%2F%20Android%2017-1428A0?style=flat-square" alt="One UI 9.0 / Android 17" />
</p>

---

> [!WARNING]
> **Versão Experimental (`0.1.0-experimental`)**
> Este módulo foi desenvolvido por engenharia reversa e testado especificamente no **Samsung Galaxy Tab S10 FE Wi-Fi (`SM-X520`)** rodando **One UI 9.0 (Android 17)**.
> Vários hooks dentro do `TouchWizHome` (`com.sec.android.app.launcher`) apontam para classes ofuscadas pelo R8 específicas desta compilação da One UI. Em outros aparelhos ou versões da One UI, alguns hooks podem não atuar ou exigir remapeamento (veja [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#porting-to-other-devices-or-one-ui-builds)). Todos os hooks possuem proteção `try/catch` para evitar bootloops, mas **use por sua conta e risco**.

---

## Por que o DeXisBack existe?

Nas versões mais recentes da One UI, a Samsung removeu o tradicional **"DeX Clássico"** estilo computador da tela interna dos tablets, deixando apenas o novo modo desktop híbrido — mantendo a interface clássica de PC (`DexSpace`, barra de tarefas inferior completa com bandeja do sistema, painéis rápidos, calendário, menu de contexto da área de trabalho etc.) restrita exclusivamente a **telas externas / sem fio**.

Porém, **o DeX Clássico continua inteiramente presente nos APKs do sistema na One UI 9** (`TouchWizHome_2017.apk` e `SystemUI.apk`) — tanto que ele aparece nativamente ao ativar *"Simular telas secundárias"* nas Opções do Desenvolvedor.

O **DeXisBack** é um módulo Xposed / LSPosed open source que desbloqueia e adapta essa interface nativa do DeX externo para rodar com total fidelidade e fluidez diretamente na tela interna do tablet (`Display#0`).

---

## Funcionalidades

- **DeX Clássico direto na tela interna** — Roda a interface autêntica do Samsung DeX estilo PC (`DexSpace`, barra de tarefas inferior, Gaveta de Aplicativos, Pesquisa/Finder, Bandeja do Sistema, Painel Rápido e Calendário) diretamente na tela do tablet.
- **Experiência completa de janelas de PC** — Janelas livres flutuantes, encaixe lado a lado (tela dividida), controles de minimizar/restaurar/fechar, barra de status superior oculta e revelação dos botões ao deslizar do topo ou encostar o mouse em apps em tela cheia.
- **Widgets e menu de contexto com 3 opções na área de trabalho** — Libera widgets na área de trabalho do DeX e oferece o menu completo (**Papel de parede**, **Widgets** e **Configurações**) tanto no **clique com o botão direito** quanto ao **segurar o dedo** na área de trabalho.
- **Entrada e saída práticas** — Ative pelo aplicativo ou pelo botão no Painel Rápido, e saia diretamente pelo botão **"Desconectar visor"** no painel rápido do próprio DeX, sem precisar abrir o app.
- **Animação de transição em tela cheia** — Transição suave `"Samsung"` ↔ `"Samsung DeX"` com `SamsungSharpSans-Bold` e efeito óptico de materialização/desmaterialização.
- **Aplicativo nativo no estilo One UI 9** — Interface fiel à One UI 9 (Modo Claro/Escuro automático, blocos de foco de `26dp`, cabeçalho expansível, ícone adaptativo 3D + ícone temático monocromático) com opções de escala da barra de tarefas (`1,25x`, `1,5x`, `1,75x`), ocultamento da barra de status e janelamento.

---

## Correções e Adaptações para a Tela Interna

Como a Samsung projetou o `DexSpace` exclusivamente para monitores externos de `160 dpi`, diversas correções e ajustes no sistema precisaram ser feitos para que ele funcionasse de forma natural e bem proporcionada na tela interna de alta densidade do tablet:

- **Limites e encaixe das janelas**: Zerados os stable insets superiores no `system_server` e na SystemUI para que janelas maximizadas e divididas encostem em `y = 0` (eliminando o espaço fantasma de `53px` da barra de status) e terminem rente acima da barra de tarefas sem clipar.
- **Densidade automática de `952dp`**: Ajusta a largura mínima para `952dp` (`242 dpi` em `1440×2304`) enquanto o DeX Clássico está ativo para manter proporções adequadas de desktop, restaurando exatamente o DPI anterior (padrão ou customizado) ao sair.
- **Proporção da barra, bandeja e popups**: Corrigida a escala individual de componentes na `DexTaskbarWindow`, ícones da bandeja (Wi-Fi, Bateria e Notificações compactos; Som, Captura de tela e Data/Hora no tamanho confortável), Gaveta de Apps e popup do Calendário (incluindo ampliação da fonte no `RemoteViews`).
- **Painel de volume único**: Suprimida a barra de volume duplicada da SystemUI durante o DeX Clássico para exibir somente a barra de volume do DeX.
- **Animação sem engasgos**: A troca de DPI foi movida para background após o término do movimento do logo para evitar travamentos de relayout durante a animação a 90 FPS.
- **Adaptação para tela sensível ao toque**: Adicionado suporte a toque longo em espaços vazios da área de trabalho (já que o DeX externo só escutava clique direito de mouse) e habilitado o detector de barra superior em tela cheia no `Display#0`.

---

## Capturas de Tela

| Aplicativo One UI 9 | Botão no Painel Rápido |
| :---: | :---: |
| ![App One UI 9](docs/screenshots/01_companion_app.jpg) | ![Painel Rápido](docs/screenshots/02_quick_settings_tile.jpg) |

| Área de Trabalho DeX Clássico | Área de Trabalho com Widgets e Atalhos |
| :---: | :---: |
| ![Desktop DeX Clássico](docs/screenshots/03_classic_dex_desktop.jpg) | ![Widgets no Desktop](docs/screenshots/04_desktop_widgets.jpg) |

| Janela Livre estilo PC | Prévia de Encaixe de Janelas |
| :---: | :---: |
| ![Janela Livre](docs/screenshots/05_freeform_window.jpg) | ![Encaixe de Janelas](docs/screenshots/06_window_snapping.jpg) |

| Janelas Divididas 50/50 | Janela Maximizada (Topo e Base Exatos) |
| :---: | :---: |
| ![Tela Dividida](docs/screenshots/07_split_screen_windows.jpg) | ![Janela Maximizada](docs/screenshots/08_maximized_window.jpg) |

---

## Pré-requisitos

Para utilizar o **DeXisBack** no Galaxy Tab S10 FE (`SM-X520`), você precisa da seguinte base de root e Xposed:

1. **Temp root por `dirtyfrag` do `diabl0w`**
2. **KernelSU próprio para Samsung do `diabl0w`**
3. **Zygisk Next**
4. **LSPosed** (ou fork compatível, como o Vector)

> [!NOTE]
> O DeXisBack **não** depende de binário `su` em tempo de execução — todas as operações privilegiadas (`Settings.Global`, troca de DPI via `IWindowManager`, alternância do modo Desktop no WMShell e reinício do `TouchWizHome`) rodam diretamente pelo hook na SystemUI.

---

## Instalação e Uso

1. Baixe o arquivo `DeXisBack-v0.1.0-experimental.apk` na aba [Releases](https://github.com/teteonauta/DeXisBack/releases) (ou compile pelo código-fonte abaixo) e instale no tablet.
2. Abra o **LSPosed** (ou Vector) e ative o módulo **DeX Clássico**.
3. Certifique-se de que os 4 escopos recomendados estejam marcados:
   - `Estrutura do sistema` (`android`)
   - `Interface do sistema` (`com.android.systemui`)
   - `Início de One UI` (`com.sec.android.app.launcher`)
   - `Configurações` (`com.android.settings`)
4. **Reinicie o tablet uma vez** para carregar todos os hooks.
5. Para ativar o DeX Clássico:
   - Abra o app **DeX Clássico** e ative a chave principal no topo, **ou**
   - Adicione o botão **DeX Clássico** ao Painel Rápido para alternar com 1 toque.
6. Para sair do DeX Clássico a qualquer momento, basta tocar em **"Desconectar visor"** dentro do painel rápido do próprio DeX (ou desativar pelo app/botão).

---

## Como Funciona (Resumo Técnico)

O módulo coordena hooks em quatro processos do sistema Android:

| Processo Alvo | Arquivo | Função |
|---|---|---|
| `com.sec.android.app.launcher` | [`LauncherDexSpaceHook.kt`](app/src/main/java/com/teteonauta/tabs10fe/classicdex/hooks/LauncherDexSpaceHook.kt) | Quebra o ciclo do Dagger em `HoneySpaceComponentManager` (`u5.f`), força `SpaceSession.getSpaceName(0) -> "Dex"`, libera `DisplayHelper.isDeviceDisplay(0)` dentro de `TaskbarControllerImpl.createView()`, escala barra/bandeja/apps/calendário, intercepta `qa.h` (*Desconectar visor*), destrava `SUPPORT_WIDGET_IN_DEX`, mantém as 3 opções em `mc.b` e adiciona toque longo no `HomeView`. |
| `com.android.systemui` | [`SystemUiDesktopHook.kt`](app/src/main/java/com/teteonauta/tabs10fe/classicdex/hooks/SystemUiDesktopHook.kt) | Oculta a StatusBar superior e zera seus `providedInsets` (`paramsForRotation[0..3]`), sincroniza `CaptionGlobalState` e `DisplayLayout`/`DesktopModeUtils` no WMShell, instala o `CaptionInputEventReceiver` para tela cheia, suprime o volume duplicado da SystemUI, gerencia a densidade `952dp` via `IWindowManager` e renderiza a animação de transição em tela cheia a 90 FPS. |
| `android` (`system_server`) | [`SystemServerDexHook.kt`](app/src/main/java/com/teteonauta/tabs10fe/classicdex/hooks/SystemServerDexHook.kt) | Mantém o recurso desktop ativo e usa uma flag `@Volatile` totalmente livre de locks (atualizada por `ContentObserver`, sem IPC sob `WindowManagerGlobalLock`) para zerar `outInsets.top` em `WindowManagerService.getOverrideStableInsetsLocked(0, rect)`, impedindo o deslocamento de `+53px` nas janelas maximizadas. |
| `com.android.settings` | [`SettingsDexHook.kt`](app/src/main/java/com/teteonauta/tabs10fe/classicdex/hooks/SettingsDexHook.kt) | Desbloqueia flags de modo desktop interno em `DesktopStateImpl` e `ExternalDisplayUtils.isInternalDexSupportedInDevice()`. |

Para uma explicação técnica completa de cada descoberta de engenharia reversa, diagramas de fluxo e guia de como portar para outros tablets ou versões da One UI, leia **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**.

---

## Compilando pelo Código-Fonte

### Requisitos
- **JDK 17 ou 21**
- **Android SDK** com `compileSdk = 35` (`platforms/android-35` e `build-tools/35.0.0`)

### Comandos

```bash
git clone https://github.com/teteonauta/DeXisBack.git
cd DeXisBack
./gradlew assembleDebug
```

O APK compilado será gerado em `app/build/outputs/apk/debug/app-debug.apk`.

---

## Créditos e Agradecimentos

Este projeto só foi possível graças à comunidade de root, kernel e Xposed:

- **[`diabl0w`](https://github.com/diabl0w)** — Pelo temp root **`dirtyfrag`** e pelo **KernelSU próprio para Samsung** que possibilitaram o root e o uso de módulos no Galaxy Tab S10 FE.
- Equipe do **Zygisk Next** (Dr-TSNG / 5ec1cff) — Pela implementação standalone do Zygisk utilizada com o KernelSU.
- Desenvolvedores do **LSPosed** e **Vector** — Pelo framework Xposed moderno em ART que executa todos os hooks do módulo.
- **rovo89** — Pela [Xposed Framework API](https://github.com/rovo89/XposedBridge) (`de.robv.android.xposed:api:82`, Licença Apache 2.0).
- **Samsung Electronics** — Samsung, One UI, Samsung DeX e Samsung Sharp Sans são marcas registradas/propriedade da Samsung Electronics Co., Ltd. Este projeto é um módulo comunitário independente e sem fins lucrativos, sem qualquer vínculo com a Samsung.

---

## Licença

Este projeto é de código aberto sob a **[Licença MIT](LICENSE)**.
Qualquer pessoa pode usar, estudar, modificar, adaptar para outros dispositivos Samsung e redistribuir este trabalho livremente, mantendo os créditos e o aviso da licença.
