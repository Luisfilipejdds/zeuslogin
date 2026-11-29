# Resource pack do ZeusLogin — fonte Mobitale Versalete

Este pack existe só para registrar a fonte `zeuslogin:versalete`, usada em todo texto que
o ZeusLogin mostra ao jogador (chat, títulos, action bar, telas de kick).

## O que falta para funcionar

O arquivo da fonte **não está aqui** — você precisa colocá-lo:

```
resourcepack/
├─ pack.mcmeta
└─ assets/zeuslogin/font/
   ├─ versalete.json   (já pronto)
   └─ mobiv__.otf      ← FALTA: baixe e coloque aqui
```

1. Baixe a fonte **Mobitale Versalete** (arquivo `Mobiv__.otf`, autoria de Fereydoun Rostam)
   direto do **dafont.com**.
2. Coloque o `.otf` em `assets/zeuslogin/font/` com o nome **exato** `mobiv__.otf`
   (tudo minúsculo — o Minecraft diferencia maiúsculas no caminho de asset).
3. Zipe o **conteúdo** da pasta `resourcepack/` (o `pack.mcmeta` tem que ficar na raiz do
   zip, não dentro de uma subpasta).
4. Hospede o zip e aponte no `server.properties` de cada backend:
   ```
   resource-pack=https://seu-host/zeuslogin.zip
   resource-pack-sha1=<sha1 do zip>
   require-resource-pack=true
   ```

## ⚠️ Licença — leia antes de usar num servidor monetizado

A licença da Mobitale Versalete é **conflitante entre as fontes que hospedam o arquivo**:
o dafont.com original marca como "100% Free", mas sites-espelho que redistribuem o mesmo
arquivo marcam como "uso pessoal apenas". Isso é comum em fontes antigas do dafont que não
vêm com licença formal anexada.

Se o seu servidor tem loja, ranks pagos ou doações, **confira o arquivo de licença/readme
que vem dentro do .zip baixado direto do dafont.com** antes de distribuir o pack aos
jogadores. Não presuma que o uso comercial está liberado.

## Ajustes e verificação

- `size` e `oversample` em `versalete.json` são chute inicial (11.0 / 8.0). Ajuste olhando
  no jogo — não existe valor universal, depende de como a fonte foi desenhada.
- **Teste a acentuação.** Fontes antigas do dafont nem sempre cobrem á, ç, ã, é. Se algum
  caractere aparecer como quadrado, ou você troca as mensagens para texto sem acento, ou
  desliga a fonte (`font.enabled: false` nos dois configs do plugin).
- O provider está declarado como `"type": "ttf"` mesmo apontando para um `.otf` — o
  Minecraft costuma aceitar contornos OpenType por esse provider. Se não renderizar,
  converta o arquivo para `.ttf` e atualize o nome em `versalete.json`.

## Se você não vai usar resource pack

Ponha `font.enabled: false` no `config.yml` do **Velocity** e no do **Paper**. As mensagens
continuam funcionando, só saem na fonte padrão do Minecraft.

`pack_format: 75` corresponde a 1.21.11. O `min_format`/`max_format` deixa o pack válido de
1.21.9 em diante.
