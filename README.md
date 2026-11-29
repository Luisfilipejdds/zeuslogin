# ZeusLogin

Sistema de autenticação para servidor Minecraft que aceita conta pirata **e** conta
original ao mesmo tempo — no estilo do nLogin/AuthMe, mas escrito do zero para
**Velocity 3.4 + Paper 1.21.11**.

- Conta pirata: `/registre [senha] [senha]` uma vez, depois `/login [senha]`.
- Conta original: **entra sozinha**, nunca digita senha.
- Nick de conta original **não pode** ser usado por pirata — leva kick.
- Antes de autenticar o jogador não anda, não interage, não fala e não usa comando.

---

## Por que dois módulos

| Jar | Onde vai | Papel |
|---|---|---|
| `ZeusLogin-Velocity-1.0.0.jar` | `plugins/` do **proxy** | Decide quem é original, guarda as senhas, roda os comandos |
| `ZeusLogin-Paper-1.0.0.jar` | `plugins/` de **cada backend** | Só tranca o jogador até o proxy mandar liberar |

Verificar conta original de verdade só é possível na **fase de login do protocolo**, antes
de o jogador existir como entidade. Quem tem esse gancho é o proxy
(`PreLoginEvent` → `forceOnlineMode()`), não o Paper. Por isso o proxy é a autoridade.

Efeito colateral bom: a senha digitada em `/login` **nunca chega no servidor Paper** — o
comando é resolvido no proxy e não é encaminhado. Ela não aparece em log de backend nenhum.

---

## Requisitos

| Item | Versão | Observação |
|---|---|---|
| Proxy | **Velocity 3.4.x** | |
| Java do **proxy** | 17+ | |
| Backend | Paper **1.21.11** | |
| Java do **backend** | 21+ | |
| Banco | SQLite (padrão) ou MySQL | Trocado só no `config.yml` |

> Para Velocity **4.x** o código compila igual: troque `<velocity.version>` para `4.0.0`
> no `pom.xml` raiz e `<maven.compiler.release>` de 17 para 25 em
> `zeuslogin-velocity/pom.xml`. Nesse caso o proxy precisa de Java 25.

---

## Instalação

### 1. Proxy (`velocity.toml`)

```toml
online-mode = false
player-info-forwarding-mode = "modern"
forwarding-secret-file = "forwarding.secret"
force-key-authentication = false
log-command-executions = false

[advanced]
forward-commands-if-rate-limited = false
```

`online-mode = false` é obrigatório — é isso que permite ao plugin ligar a verificação da
Mojang **por jogador** em vez de para todo mundo.

`force-key-authentication = false` é obrigatório para conta pirata **falar no chat**. Conta
sem login na Mojang não tem chave de perfil assinada, e o cliente desliga o próprio chat
com *"Chat disabled due to missing profile public key"*. Não é o plugin bloqueando.

`log-command-executions` **tem que ficar false**. Ligado, o Velocity grava
`/login <senha>` em texto puro no console e no arquivo de log. O plugin avisa no boot se
achar isso ligado.

`forward-commands-if-rate-limited` **deve ficar false** (o padrão do Velocity é `true`).
Quando um jogador manda dois comandos com menos de `command-rate-limit` ms de intervalo
(Enter duplo, macro, mod de login automático), o Velocity não executa o segundo: ele o
**repassa ao backend**, sem passar pelo plugin. Se for um `/login <senha>`, a senha viaja
até o Paper. O módulo Paper esconde essas linhas do log como rede de segurança, mas o
certo é não deixar o comando chegar lá. O plugin avisa no boot se achar isso ligado.

### 2. Backend (`config/paper-global.yml`)

```yaml
proxies:
  velocity:
    enabled: true
    online-mode: true
    secret: "<mesmo conteúdo do forwarding.secret do Velocity>"
```

E no `server.properties` de cada backend:

```properties
online-mode=false
enforce-secure-profile=false
```

`enforce-secure-profile=false` é o par do `force-key-authentication` acima — sem os dois,
jogador pirata entra mudo.

> **Feche a porta dos backends no firewall.** Com modern forwarding o Paper já recusa quem
> não vem do proxy, mas deixar a porta aberta na internet é convite para tentativa.

### 3. Os jars

```
proxy/plugins/ZeusLogin-Velocity-1.0.0.jar
servidor1/plugins/ZeusLogin-Paper-1.0.0.jar
servidor2/plugins/ZeusLogin-Paper-1.0.0.jar
```

Suba tudo uma vez para gerar os configs, desligue e faça o passo 4.

### 4. O segredo compartilhado (obrigatório)

`plugins/zeuslogin/config.yml` do **Velocity**:
```yaml
security:
  backend-secret: "algo-aleatorio-longo-que-so-voce-sabe"
```

`plugins/ZeusLogin/config.yml` de **cada Paper** — o mesmo valor, idêntico:
```yaml
backend-secret: "algo-aleatorio-longo-que-so-voce-sabe"
```

Isso é o que impede um cliente modificado de mandar "estou autenticado" direto para o
backend. Se os valores não baterem, ninguém destrava e o console avisa.

### 5. MySQL (opcional)

```yaml
storage:
  type: MYSQL
  mysql:
    host: localhost
    port: 3306
    database: zeuslogin
    username: zeuslogin
    password: troque-esta-senha
```

Use MySQL se tiver mais de um proxy. Com SQLite o arquivo fica em
`plugins/zeuslogin/accounts.db`.

---

## Comandos

### Jogador

| Comando | Aliases | Quando |
|---|---|---|
| `/registre [senha] [senha]` | `register`, `registro`, `registrar`, `reg` | Primeira vez, conta pirata |
| `/login [senha]` | `logar`, `entrar`, `l` | Toda vez depois disso |
| `/mudarsenha [atual] [nova]` | `changepassword`, `alterarsenha`, `trocarsenha` | Já autenticado |

Conta original não usa nenhum deles.

### Staff — `/zeuslogin` (permissão `zeuslogin.admin`)

| Subcomando | O que faz |
|---|---|
| `reload` | Recarrega `config.yml` e `messages.yml` (trocar de banco ainda exige restart) |
| `info [nick]` | Tipo da conta, UUID, datas, último IP |
| `unregister [nick]` | Apaga a conta e derruba o jogador |
| `resetpassword [nick] [nova]` | Define senha nova e limpa o bloqueio |
| `forcelogin [nick]` | Destrava alguém preso na tela de login |
| `premium [nick]` | Converte conta pirata → original (confere na Mojang antes) |
| `cracked [nick] [senha]` | Converte conta original → pirata com senha inicial |
| `alts [nick]` | Contas registradas no mesmo IP |

---

## Como cada caso é tratado

**Jogador pirata, nick novo, nick não existe na Mojang**
→ entra em offline mode → `/registre` → conta `CRACKED` com hash BCrypt → destravado.

**Jogador pirata, nick já registrado**
→ `/login` → senha confere → destravado.

**Jogador original, primeira vez**
→ o proxy detecta que o nick pertence a alguém na Mojang → exige o handshake
criptografado → o jogador prova a posse → conta `PREMIUM` criada sozinha → **entra
direto**, sem senha, sem `/registre`.

**Jogador original, segunda vez em diante**
→ o banco já diz `PREMIUM` → handshake → auto-login. A Mojang não é consultada de novo.

**Pirata tentando usar o nick de um original**
→ o proxy exige o handshake → o cliente pirata não consegue completar → **não entra**.

**Mojang fora do ar, nick desconhecido**
→ por padrão (`on-mojang-unavailable: DENY`) o jogador é recusado com mensagem explicando.
É a escolha segura: tratar como pirata durante uma queda abriria justamente a janela para
alguém registrar o nick de um original.

**Errou a senha 3 vezes**
→ kick e a **conta** fica 5 minutos sem aceitar `/login`. O jogador ainda consegue
**conectar** (e é avisado do bloqueio ao entrar) — de propósito: se o bloqueio da conta
fechasse a porta, qualquer um travaria o nick de outra pessoa só errando a senha dela.
→ o **IP** que acumular 9 erros (3 × `ip-lockout-multiplier`), mesmo trocando de nick,
tem a conexão recusada por 5 minutos.
Configurável em `security.max-login-attempts`, `security.ip-lockout-multiplier` e
`security.lockout-minutes`.

---

## ⚠️ Limitação honesta: a mensagem de kick do impostor

Quando um cliente pirata tenta entrar com o nick de uma conta original, ele **é barrado** —
isso funciona. Mas **a tela de erro que ele vê é a do cliente/Mojang** ("Falha ao verificar
nome de usuário" ou parecido), não o texto bonito do `messages.yml`.

O motivo é do protocolo, não do plugin: a falha acontece dentro do handshake de
criptografia, antes de existir qualquer gancho de plugin. Nenhum plugin de auth (nLogin,
FastLogin, LibreLogin) customiza essa tela — é o mesmo limite para todos.

A mensagem `kick.premium-name-protected`, com o texto completo explicando o motivo, é usada
nos casos que o servidor de fato controla: a checagem fail-closed do `LoginListener`,
conversões feitas pela staff e configurações inconsistentes.

Os outros kicks (bloqueio por senha errada, timeout, banco fora, Mojang indisponível,
nick inválido, flood) **usam o texto do `messages.yml` normalmente**.

---

## Personalizar textos

Tudo fica em `plugins/zeuslogin/messages.yml`, formato MiniMessage
(`<red>`, `<gradient:#aaa:#fff>`, `<bold>`).

**Cuidado:** não escreva `<senha>` nem `<nick>` como texto de exemplo — o MiniMessage lê
`< >` como tag. Use colchetes: `[senha]`, `[nick]`.

A fonte customizada (`zeuslogin:versalete`) é aplicada automaticamente em toda mensagem.
Ela precisa do resource pack em `resourcepack/` — leia o `resourcepack/LEIA-ME.md`, que
inclui **um aviso de licença que você deve conferir** antes de usar num servidor
monetizado. Se não vai usar resource pack, ponha `font.enabled: false` nos dois configs.

---

## Segurança

### Como o jogador é destravado no backend

O módulo Paper começa com **todo mundo trancado** e só libera quem o proxy mandar liberar.
Essa ordem viaja assinada com **HMAC-SHA256**, e o segredo compartilhado **nunca vai no
pacote** — ele é só a chave da assinatura. Isso importa porque no Bukkit qualquer plugin
pode registrar o mesmo canal de entrada: mandar o segredo em claro entregaria a chave da
rede inteira para qualquer um deles.

Três camadas, nessa ordem:

1. o proxy **cancela o encaminhamento** de qualquer mensagem desse canal vinda de um
   jogador — um cliente modificado não chega no backend;
2. a assinatura só fecha com a chave certa, então forjar exige o segredo;
3. o timestamp assinado limita reprodução de pacote antigo.

Um segredo em branco, curto demais ou ainda no valor de exemplo **não é aviso**: os dois
módulos param de autenticar.

### O que o plugin recusa a fazer

| Situação | Comportamento |
|---|---|
| Nick de conta original usado por pirata | Handshake Mojang exigido — cliente pirata não completa |
| `/registre` num nick que a Mojang confirma ter dono | Recusado e jogador desconectado, mesmo que o pré-login tenha deixado passar |
| `/registre` sem conseguir confirmar com a Mojang | Recusado até a checagem voltar |
| Mesmo nick, **UUID Mojang diferente** do gravado | Recusado — nick reciclado não herda a conta do dono anterior |
| 3 senhas erradas | Kick + 5 min sem `/login` na conta (conectar continua liberado) |
| 9 senhas erradas do mesmo IP, trocando de nick | Conexão recusada por 5 min |
| Errar a senha de propósito para trancar o nick de outro | Não tranca: o dono continua conectando |
| Vários `/login` seguidos para ganhar tentativas extras | Uma verificação por jogador de cada vez |
| Flood de nicks aleatórios para estourar o limite da Mojang | Teto próprio de consultas/min; o limite da Mojang fica intacto |
| `/mudarsenha` com senha atual errada | Conta no mesmo limite — evita tomada de conta em PC destravado |
| Troca de servidor antes de autenticar | Bloqueada no proxy |
| Config de forwarding sem `modern` | **Autenticação desligada** — sem isso dá para conectar direto no backend e pular o proxy |

### Falha fechada

Se qualquer coisa der errado no boot — config ilegível, banco fora, auditoria reprovada,
exceção inesperada — o `PreLoginListener` é registrado **antes de tudo** e recusa toda
conexão com uma mensagem explicando.

Isso não é detalhe de estilo: numa versão anterior o registro do listener ficava depois da
auditoria, e o caminho de erro saía **sem listener nenhum**. O Velocity então aceitava todo
mundo em offline mode — inclusive nicks premium — enquanto o console jurava que a
autenticação estava desligada. Falhar fechado depende daquele registro estar no topo.

### Onde a senha passa

Só no proxy. `/login`, `/registre` e `/mudarsenha` são comandos **do proxy**, então em
condição normal não chegam ao backend. As senhas são guardadas com BCrypt custo 12 e nunca
em texto puro.

A exceção é o repasse de comando por limite de taxa do Velocity (ver
`forward-commands-if-rate-limited` na instalação). Para esse caso o módulo Paper instala um
filtro no Log4j que descarta a linha `issued server command: /login ...` (e de todo comando
do ZeusLogin que leva senha) antes de chegar ao console ou ao `logs/latest.log`.

### O que continua sendo sua responsabilidade

- **Fechar a porta dos backends no firewall.** O `modern forwarding` já recusa quem não vem
  do proxy, e o módulo Paper mantém trancado quem chegar assim mesmo — mas porta fechada é
  a defesa que não depende de config.
- **Backup do banco.** O plugin não faz.
- **Relógios sincronizados** entre proxy e backend, se forem máquinas diferentes. A
  tolerância é de 5 minutos.

## Notas de performance

- Nenhuma consulta de banco ou HTTP roda em thread de evento — tudo em `EventTask.async`
  ou no pool próprio `zeuslogin-io`.
- BCrypt custo 12 (~200-400ms por hash) roda num pool **separado** (`zeuslogin-hash`,
  `security.hash-threads`), com fila limitada. Assim uma enxurrada de `/login` não trava
  o que é barato (banco, comandos de staff); fila cheia responde "servidor ocupado" na hora.
- A Mojang só é consultada no **primeiro** acesso de um nick desconhecido. Depois disso o
  banco é a autoridade — o custo em regime é praticamente zero. Durante flood, o teto
  `premium.max-mojang-requests-per-minute` e a deduplicação de consultas simultâneas do
  mesmo nick impedem que bots estourem o rate limit da Mojang.
- O módulo Paper **não tem nenhuma task periódica**. Todo handler sai na primeira linha
  quando ninguém está trancado, inclusive o `PlayerMoveEvent`.
- O lembrete de login roda no proxy (action bar), não no backend — não custa TPS.
- Os mapas de bloqueio são limpos por uma task a cada 5 minutos, e a sessão é removida
  inteira no disconnect (nada segura referência de `Player`).

---

## Build

Precisa de **JDK 21** e Maven.

```bash
mvn clean package
```

Os jars saem em `zeuslogin-velocity/target/` e `zeuslogin-paper/target/`. Os testes
(JUnit 5) rodam junto; para rodar só eles, `mvn test`.

### Sobre o `velocity-plugin.json`

O **annotation processor do Velocity** que gera esse arquivo falha em algumas máquinas
("Unable to generate plugin file") — por exemplo com o projeto numa pasta sincronizada por
serviço de nuvem. Para o build não depender disso:

- `<proc>none</proc>` no `maven-compiler-plugin` (processor desligado);
- `velocity-plugin.json` escrito à mão em `zeuslogin-velocity/src/main/resources/`;
- `<createDependencyReducedPom>false</createDependencyReducedPom>` no shade.

**Se você mexer no `id`, `version` ou classe main da anotação `@Plugin`, atualize o
`velocity-plugin.json` junto** — não existe mais nada gerando esse arquivo.

---

## Estrutura

```
zeuslogin/
├─ zeuslogin-common/    modelo de conta, SQL, BCrypt, consulta Mojang, protocolo
├─ zeuslogin-velocity/  autoridade: decide premium x pirata, comandos, sessões
├─ zeuslogin-paper/     carcereiro: trava movimento/interação/chat/comando
└─ resourcepack/        fonte customizada (falta colocar o .otf)
```

---

## Licença

[MIT](LICENSE). Pode usar, modificar e redistribuir, inclusive em servidor comercial,
desde que mantenha o aviso de copyright e a licença.

A licença cobre o código deste repositório. A fonte usada pelo `resourcepack/` **não**
está inclusa e tem licença própria — ver `resourcepack/LEIA-ME.md`.
