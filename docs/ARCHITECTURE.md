# Arquitetura do StockFlow

## Visão geral

Aplicação web em Angular que consome uma API REST em Spring Boot, que persiste em PostgreSQL. A aplicação web nunca acessa o banco. A stack inteira sobe com `docker compose up --build`, em três contêineres:

```mermaid
flowchart LR
    browser([Navegador]) -->|"http://localhost:8080"| web
    subgraph rede_web [rede web]
        web["web: nginx<br/>arquivos do Angular<br/>proxy de /api"]
        api["api: Spring Boot"]
    end
    subgraph rede_data [rede data, sem saída para fora]
        db[("db: PostgreSQL")]
    end
    web -->|"/api, /swagger-ui"| api
    api -->|JDBC| db
```

**Por que uma origem só.** O navegador fala só com o nginx, que serve a aplicação e repassa `/api` para a API. Para o navegador, aplicação e API estão no mesmo endereço. Isso permite que o cookie de renovação seja `SameSite=Strict` e que a API não tenha CORS nenhum, o que recusa qualquer outra origem. Em desenvolvimento o `ng serve` faz o mesmo papel do nginx.

## Práticas de arquitetura

Resumo das práticas, detalhadas nas seções seguintes:

- **Monólito modular verificado por teste.** Um artefato só, dividido por domínio. Cada módulo expõe uma API pública no pacote raiz e esconde o resto em `internal/`. O Spring Modulith reprova o build em caso de acesso indevido ou ciclo.
- **Consistência pelo banco.** Saldo e movimentação mudam na mesma transação. Entrada e saída usam um `UPDATE` condicional atômico, o ajuste usa `SELECT ... FOR UPDATE`, e restrições `CHECK` são a última barreira.
- **Registros imutáveis.** Movimentações e auditoria nunca mudam: triggers recusam `UPDATE`, `DELETE` e `TRUNCATE`. Correção é uma nova movimentação.
- **Idempotência nas escritas que mexem em estoque**, com chave por intenção do usuário, hash do corpo e advisory lock.
- **Lock otimista nos cadastros.** Duas edições simultâneas nunca se sobrescrevem em silêncio: a segunda recebe `409`.
- **Erros padronizados** em Problem Details (RFC 9457), com um `type` estável por problema.
- **Esquema versionado** só por Flyway. O Hibernate apenas valida.
- **Segurança em camadas.** Token curto em memória, renovação rotativa com detecção de reutilização, perfil relido do banco a cada requisição e autorização sempre no backend.
- **Contêineres endurecidos.** Sem root, sistema de arquivos só de leitura, segredos fora do Git e só a porta da aplicação publicada.

## Monólito modular

O backend é um único artefato organizado por domínio. As fronteiras entre módulos são verificadas por teste com **Spring Modulith**. Um módulo só usa a API pública de outro (pacote raiz). Subpacotes `internal` são privados, e o build falha se houver violação ou ciclo.

| Módulo | Responsabilidade |
| ------ | ---------------- |
| `identity` | Usuários, autenticação e perfis |
| `catalog` | Produtos e categorias |
| `supplier` | Fornecedores e validação de CNPJ |
| `inventory` | Saldo e movimentações de estoque |
| `audit` | Registro e consulta das alterações de cadastro |
| `dashboard` | Indicadores (somente leitura) |
| `shared` | Tratamento de erros e utilidades sem regra de negócio |

```mermaid
flowchart TD
    catalog --> identity
    supplier --> identity
    inventory --> catalog
    inventory --> supplier
    inventory --> identity
    dashboard --> inventory
    dashboard --> catalog
    audit --> identity
    audit -.eventos.- catalog
    audit -.eventos.- supplier
    audit -.eventos.- identity
```

Quando um módulo precisa de algo de quem depende dele, a dependência é invertida. O cadastro de produto publica o evento síncrono `ProductCreated`, e o `inventory` cria o saldo zero na mesma transação. Para desativar um produto, o `catalog` consulta a interface `ProductDeactivationGuard`, que ele mesmo define e o `inventory` implementa. Assim o `catalog` nunca importa o `inventory`.

O `inventory` consulta o fornecedor pela interface `SupplierCatalog` do módulo `supplier`, no mesmo desenho do `ProductCatalog`. O `audit` depende só de `shared` e de `identity.CurrentUser`: quem altera um cadastro publica um único `AuditEvent` genérico (`shared`) e o `audit` o grava, sem importar nenhum cadastro.

**Por que não microserviços?** Saldo e movimentação precisam mudar na mesma transação. Separá-los exigiria transações distribuídas para um sistema de uma única loja.

## Núcleo de estoque

### Saldo separado do histórico

- `inventory_balances` guarda o saldo atual (consulta O(1)).
- `stock_movements` é um livro-razão imutável: cada linha registra tipo, motivo, variação, saldo anterior, saldo posterior, responsável e data.
- Os dois são gravados **na mesma transação**. O saldo nunca muda sem uma movimentação correspondente.
- Uma trigger impede `UPDATE`, `DELETE` e `TRUNCATE` nas movimentações. Correções são novas movimentações.

### Concorrência

Duas saídas simultâneas de um produto com 1 unidade não podem ser aprovadas. A validação e a alteração acontecem numa única instrução atômica:

```sql
UPDATE inventory_balances
   SET quantity = quantity + :delta
 WHERE product_id = :productId
   AND quantity + :delta >= 0
RETURNING quantity;
```

- Nenhuma linha afetada significa saldo insuficiente, e a transação é desfeita.
- O lock de linha do PostgreSQL serializa operações concorrentes sem lógica de nova tentativa na aplicação.
- Ajustes por contagem física precisam ler o saldo para calcular a diferença e usam `SELECT ... FOR UPDATE`.
- `CHECK (quantity >= 0)` no banco é a última barreira contra bugs.

Descartados: validar em Java (perda de atualização), lock otimista em tudo (falhas frequentes sob disputa) e isolamento `SERIALIZABLE` (custo em todas as transações).

### Ordem dos locks

Toda transação trava primeiro o produto e depois o saldo, nunca o contrário, o que evita deadlock.

- Movimentações leem o produto com `FOR SHARE`: várias rodam em paralelo, e um produto inativo é recusado.
- A desativação trava o produto com `FOR UPDATE` e só então confere se o saldo é zero. Uma entrada simultânea espera a desativação terminar e vê o produto inativo, ou termina antes e faz a desativação ser recusada. Nunca sobra produto inativo com estoque (cenário CT-07).
- `occurred_at` usa `clock_timestamp()`, não `now()`, para que a ordem por data siga a ordem real de gravação sob disputa.

### Fornecedor na movimentação

Compra e devolução ao fornecedor exigem um fornecedor ativo, e os demais motivos o proíbem (RN18). A movimentação lê o fornecedor com `FOR SHARE`, depois do produto e antes do saldo, e a desativação do fornecedor trava com `FOR UPDATE`. Uma compra simultânea à desativação termina antes dela ou é recusada com `422`, e nunca sobra compra gravada depois de a desativação valer (CT-12). O fornecedor só entra no hash de idempotência quando informado, para que o reenvio de chaves antigas continue devolvendo a movimentação original.

### Idempotência

Os endpoints de movimentação exigem o header `Idempotency-Key`. Um reenvio, como duplo clique ou nova tentativa de rede, devolve a movimentação original com `200` e o header `Idempotent-Replayed: true`, em vez de alterar o saldo de novo.

- Antes de qualquer regra de negócio, a transação pega um advisory lock do PostgreSQL derivado de (usuário, chave), com `pg_advisory_xact_lock`. Reenvios paralelos da mesma chave são serializados: o segundo espera e encontra a movimentação já gravada. Sem isso, o segundo poderia esbarrar numa regra (como saldo insuficiente) antes de ver a chave e responder `422` em vez de devolver o original.
- A movimentação guarda um hash do corpo da requisição. A mesma chave com outro conteúdo responde `409` (`/problems/idempotency-key-reused`).
- A restrição `UNIQUE (usuário, chave)` continua como última barreira.

## Segurança

### Acesso e renovação

- **Access token** JWT HS256 de 15 minutos, validado pelo OAuth2 Resource Server do Spring Security, sem tolerância de relógio. Leva só `sub`, `iat`, `exp` e `jti`. O segredo vem de `STOCKFLOW_JWT_SECRET` e a API não sobe sem ele.
- **Refresh token** opaco de 256 bits, válido por 7 dias, enviado em cookie `HttpOnly`, `Secure`, `SameSite=Strict` e `Path=/api/v1/auth`. O banco guarda apenas o SHA-256.
- **Perfil e status** não vão no token. Cada requisição relê o usuário no banco, então desativação e troca de perfil valem na chamada seguinte.
- `Authorization` é ignorado em `/auth/login` e `/auth/refresh`, para um acesso expirado não impedir a renovação.

### Login sem vazamento

O login sempre compara a senha uma única vez, contra um hash fictício quando o e-mail não existe. E-mail inexistente, usuário inativo e senha errada devolvem a mesma resposta `401`, no mesmo tempo aproximado.

### Rotação e reutilização

```mermaid
sequenceDiagram
    participant C as Cliente
    participant A as API
    participant D as Banco
    C->>A: POST /auth/refresh (cookie)
    A->>D: UPDATE ... SET revoked_at WHERE hash AND ativo RETURNING user_id
    alt linha afetada
        A-->>C: 200, novo acesso e novo cookie
    else token já revogado e ainda válido
        A->>D: revoga todas as credenciais do usuário
        A-->>C: 401
    else desconhecido ou expirado
        A-->>C: 401
    end
```

Conferir e consumir a credencial é um único `UPDATE` condicional, então de duas renovações simultâneas só uma vence (CT-09). A revogação em massa fica fora do rollback do `401`.

### Revogação de sessões

Desativar o usuário, mudar o perfil e trocar a própria senha revogam todas as credenciais de renovação na mesma transação. Editar só nome ou e-mail não revoga.

### Último administrador

Toda operação que pode tirar um ADMIN ativo (desativar, rebaixar) toma antes um `pg_advisory_xact_lock` global, depois confere se existe outro ADMIN ativo. Sem o lock, dois ADMINs se desativando juntos passariam os dois pela checagem (CT-08). Ninguém desativa a si mesmo nem altera o próprio perfil.

### Autorização

- Perfis `ADMIN`, `MANAGER` e `OPERATOR`, aplicados no backend por regra de URL.
- A matriz do PRD §3.1 é testada por endpoint e por perfil. Um teste percorre os mapeamentos da API e falha quando um endpoint novo nasce sem linha na matriz.
- Senhas com BCrypt, de 10 caracteres a 72 bytes (limite do algoritmo).

## Cadastros e auditoria

### Categorias em dois níveis

A árvore tem no máximo dois níveis (RN19). Quem depende de uma categoria ativa a lê com `FOR SHARE` e relê o estado, e quem a desativa trava com `FOR UPDATE` e só então conta as dependências. A ordem de aquisição é sempre produto, categoria, e na árvore filha antes do pai, o que evita deadlock.

| Disputa | Resultado garantido |
| ------- | ------------------- |
| Desativar categoria × criar produto nela (CT-10) | Nunca produto ativo em categoria inativa |
| Desativar raiz × criar subcategoria (CT-11) | Nunca subcategoria ativa sob raiz inativa |
| Dar pai a uma raiz × criar subcategoria nela (CT-11) | Nunca três níveis |

Nome de categoria é único entre irmãs, sem diferenciar maiúsculas nem acentos, por índice único. Como `NULL` nunca é igual a `NULL`, o índice usa `COALESCE(parent_id, 0)` para as raízes também não se repetirem.

### Lock otimista

Os três `PUT` (categoria, produto e fornecedor) exigem `version`. A versão é comparada de forma explícita, e o `@Version` com `saveAndFlush` segura a corrida em que duas edições passam juntas pela comparação. Uma das duas recebe `409` (CT-14). Edição sem mudança devolve `200`, não avança a versão e não gera auditoria. A categoria toma `FOR UPDATE` antes de editar e por isso depende da comparação explícita, enquanto produto e fornecedor dependem do `@Version`.

### Auditoria

Toda criação, edição, ativação e desativação de produto, categoria, fornecedor e usuário gera um registro em `audit_logs`, na mesma transação da alteração. Se a gravação do registro falhar, a alteração é desfeita (FR-029). O registro guarda só os campos que mudaram, em `{"campo": {"from": ..., "to": ...}}`, e nunca senha, hash ou credencial: a troca de senha grava só `{"password": "changed"}`. A tabela é imutável por trigger (`UPDATE`, `DELETE` e `TRUNCATE`) e a consulta é restrita ao ADMIN, sem endpoint de escrita. Movimentações de estoque não entram no log, porque já são o próprio histórico.

## Painel e desempenho

### Instantâneo único

`GET /api/v1/dashboard` (ADMIN e MANAGER) executa uma consulta por indicador, todas dentro de **uma transação somente leitura em `REPEATABLE_READ`**. Assim o saldo, o estoque baixo, as últimas movimentações e o resumo do período enxergam o mesmo instante do banco, mesmo com escritas simultâneas (CT-15). Com `READ_COMMITTED` o teste reprovou em 208 de 1601 leituras, com leituras incoerentes entre saldo e movimentação, o que justifica o nível mais forte. O período é semiaberto (`from` inclusivo, `to` exclusivo), com padrão de 30 dias e máximo de 366. O resumo sempre devolve as 8 linhas de motivo, na ordem do enum, para o formato não mudar com o período.

### Documentação da API

Cada operação declara, com `@ApiProblems`, os problemas de erro que pode devolver e os perfis que a acessam. A configuração do OpenAPI completa o `401`, o `403` e o `500`, agrupa as respostas por status em `application/problem+json`, acrescenta os perfis à descrição e publica o catálogo de erros na descrição da API. Um teste percorre as operações da matriz de permissões e reprova qualquer uma sem resumo, perfis, descrição de parâmetros ou respostas de erro coerentes.

### Como a carga foi medida

O k6 roda 4 cenários em paralelo, somando 20 usuários virtuais: consultas (9), escritas (4), painel (3) e saídas concorrentes (4, sobre 5 produtos com 200 unidades). Toda chave de idempotência leva o identificador da rodada, para rodadas seguidas no mesmo banco não virarem reenvio. Ao final, o `perf/run.sh` confere 8 invariantes por SQL e compara as saídas `201` com as movimentações gravadas. A massa de referência é gerada em SQL puro, respeita todas as restrições do esquema e só roda em banco local. O resultado e o ambiente estão no README.

## Persistência

| Tema | Decisão |
| ---- | ------- |
| Esquema | Flyway é a única fonte. Hibernate apenas valida (`ddl-auto=validate`). |
| Datas | `timestamptz` em UTC, `Instant` em Java |
| Quantidade e dinheiro | `BigDecimal`, `NUMERIC(14,3)` e `NUMERIC(19,4)`. Aceita produtos a granel. |
| Exclusão | Nenhuma exclusão física. Registros são desativados. |
| Cadastros | Lock otimista (`@Version`) mais comparação explícita da versão contra edições simultâneas |
| Busca | `unaccent` + `pg_trgm` para busca por nome sem acento, em produtos e fornecedores |
| Migrações | `V6` auditoria, `V7` categorias, `V8` detalhes do produto, `V9` fornecedores, `V10` fornecedor na movimentação, `V11` índice de cobertura do período para o painel. A regra de fornecedor obrigatório nasce `NOT VALID`, porque as movimentações antigas são imutáveis e não têm fornecedor |

## Erros

Todas as respostas de erro seguem a **RFC 9457 (Problem Details)**, com um `type` estável por problema, por exemplo `/problems/insufficient-stock`. Assim o frontend reage ao tipo do erro, não ao texto da mensagem.

## Aplicação web

Angular 22 sem zone.js, com componentes *standalone*, *signals*, TypeScript estrito e Angular Material. As pastas espelham os módulos do backend (`inventory`, `catalog`, `suppliers`, `dashboard`, `users`, `audit`). Um `core` reúne sessão, interceptor, guardas, erros, formatação e listas. Cada área é carregada sob demanda.

### Sessão

- **Token só em memória.** O access token nunca vai para `localStorage` nem `sessionStorage`, porque qualquer script injetado o leria.
- **Restauração ao abrir.** A aplicação chama `POST /auth/refresh` antes de desenhar a primeira tela. O cookie de renovação, que o JavaScript não lê, devolve um token novo, e recarregar a página não pede senha.
- **Cookie de sessão do navegador.** O cookie não tem `Max-Age`, então fechar o navegador encerra a sessão, o que importa num computador compartilhado da loja. A validade de 7 dias continua valendo no servidor.
- **Uma renovação por vez, também entre abas.** Num `401`, o interceptor faz uma única renovação compartilhada por todas as requisições que falharam juntas. Depois repete cada uma com os mesmos cabeçalhos, inclusive o `Idempotency-Key`. A renovação roda sob uma trava entre abas (Web Locks API). Sem ela, duas abas renovando com o mesmo cookie disparariam a detecção de reutilização e derrubariam todas as sessões do usuário.
- **Saída em todas as abas.** O logout avisa as outras abas por `BroadcastChannel`, e todas voltam ao login.
- **Falha de rede não desloga.** Só uma recusa definitiva do servidor encerra a sessão. Sem rede ou com erro `5xx`, a sessão continua, porque o cookie pode ainda valer.
- **Perfil relido após `403`.** Se o perfil mudou, o menu e as guardas passam a refletir o atual.

### Perfis e rotas

Cada rota declara os perfis que a acessam e o seu lugar no menu. A mesma declaração monta o menu, protege a rota e escolhe a tela inicial de cada perfil: o operador entra no Estoque, e gerente e admin no Dashboard. Esconder telas é só conveniência, porque a autorização real é do backend. Quem digita o endereço de uma tela proibida vê "Acesso negado".

### Movimentação e idempotência

A chave de idempotência (UUID) nasce com a **intenção** do usuário de registrar uma movimentação, e não com o formulário ou com o clique:

| Situação | O que acontece com a chave |
| -------- | -------------------------- |
| Sem resposta, tempo esgotado ou `5xx` (o servidor pode ter gravado) | É reaproveitada no reenvio, se o conteúdo não mudou |
| O usuário muda um campo depois de uma resposta desconhecida | Uma chave nova é gerada, porque é outra operação |
| Resposta definitiva (sucesso ou recusa) | Descartada. A próxima movimentação usa outra chave |

Assim, o reenvio depois de a rede cair não duplica a saída, e duas vendas iguais seguidas continuam sendo duas movimentações. Os dois casos são provados no teste de ponta a ponta.

### Números e datas

- **Entrada como no Brasil.** Quantidades e valores são digitados como `1.234,5` e convertidos para a forma canônica (`1234.5`) antes do envio. O limite é de 11 dígitos inteiros e 3 casas na quantidade ou 4 no dinheiro. Isso soma 15 dígitos, o máximo que o `number` do JavaScript guarda sem perda.
- **Sem erro de ponto flutuante na prévia do ajuste.** A diferença entre a contagem e o saldo é calculada em milésimos inteiros (`BigInt`).
- **Exibição** com `Intl.NumberFormat` em pt-BR, com as casas que o valor tiver: até 3 na quantidade e até 4 no dinheiro, nunca menos de 2. Um teste com a massa de referência confere números da tela contra o JSON da API, sem casa perdida.
- **Datas.** A API trabalha em UTC, e a tela mostra o horário de São Paulo. O filtro "de/até" por dia vira o período semiaberto em UTC que a API espera: o último dia escolhido vira o início do dia seguinte.

### Erros e listas

- O erro da API é tratado pelo `type` do Problem Details, e não pelo texto. Erros de validação caem no campo certo do formulário, e um SKU, CNPJ ou e-mail repetido aparece no próprio campo. A edição concorrente (`409`) oferece recarregar os dados atuais, e uma regra violada (`422`) mostra a mensagem do servidor.
- Filtros e página das listas ficam na URL. Dá para compartilhar o endereço, e o botão voltar do navegador restaura a lista.

### Acessibilidade

Há um atalho "Pular para o conteúdo" no início da página. Na troca de tela o foco vai para o título, e a aba do navegador ganha o nome da tela. O indicador de foco é reforçado para quem navega pelo teclado, as tabelas têm nome e a lista vazia é anunciada aos leitores de tela. Quatro fluxos de ponta a ponta são feitos só com o teclado.

### O que a API ganhou para a aplicação

Só campos de leitura, sem regra de negócio nova:
- `active` no saldo;
- nome do produto e do autor nas últimas movimentações do painel;
- nome do autor na auditoria, lido na hora da consulta, para mostrar o nome atual.

Além disso, o cookie de renovação deixou de ter `Max-Age`.

## Execução em contêineres

| Prática | Como foi aplicada |
| ------- | ----------------- |
| Imagem final só com o necessário | Construção em estágios: JDK e Maven, ou Node, só no estágio de construção. A imagem final leva a JRE, ou o nginx com os arquivos estáticos |
| Cache de camadas | Dependências numa camada própria, antes do código. O jar do Spring Boot é extraído em camadas, e mudar o código troca só a camada da aplicação, de cerca de 240 kB |
| Sem root | API com usuário próprio (uid 10001), web com `nginx-unprivileged`, PostgreSQL com o usuário `postgres` |
| Superfície mínima | API e web com sistema de arquivos só de leitura (só `/tmp` grava), sem nenhuma *capability* do Linux e com `no-new-privileges` |
| Rede | O banco fica numa rede interna sem saída para fora, que só a API alcança. Só a web é publicada, e só em `127.0.0.1` |
| Saúde e ordem de subida | Verificação de saúde em cada serviço. A API só sobe com o banco saudável, e a web só com a API saudável |
| Segredos | Lidos de um `.env` fora do Git (há um `.env.example` de modelo). O compose recusa subir sem eles, e nenhum segredo vai para a imagem |
| Memória | Limite por serviço (512, 768 e 64 MB), e o heap da JVM é uma fração do limite do contêiner |
| Repetibilidade | Imagens base Alpine com a versão fixada na tag |
| Cabeçalhos HTTP | `Content-Security-Policy` com scripts só da própria origem, `nosniff`, `Referrer-Policy` e `frame-ancestors 'none'`. Cache de um ano para arquivos com hash no nome e `no-cache` no `index.html`. Compressão gzip |
| Proxy | Repassa os cabeçalhos `X-Forwarded-*`, e a API os honra, para o Swagger anunciar o endereço público |
| Testes | Ficam fora do `docker build`, porque o Testcontainers precisa do Docker do host. O CI roda os testes e constrói as duas imagens a cada mudança |

O `backend/compose.yaml` continua existindo só para o banco de desenvolvimento, que o Spring Boot sobe sozinho no `./mvnw spring-boot:run`.

**Limite conhecido.** O cookie de renovação é `Secure`. O navegador o aceita em `http://localhost`, mas noutro endereço sem HTTPS a sessão não renova. Expor a stack fora da máquina pede HTTPS na frente do nginx.

## Decisões

As decisões técnicas foram registradas como ADRs locais durante o desenvolvimento. O resumo de cada uma:

| # | Decisão | Problema | Escolha | Alternativa descartada |
| - | ------- | -------- | ------- | ---------------------- |
| 1 | Monólito modular | Saldo e movimentação precisam mudar juntos, num sistema de uma loja | Um artefato com módulos por domínio, fronteiras verificadas pelo Spring Modulith | Microserviços, que exigiriam transação distribuída. Camadas técnicas, que espalham o domínio. Módulos Maven, que pesam o build cedo demais |
| 2 | Concorrência no saldo | Duas saídas simultâneas não podem vender a mesma unidade | `UPDATE` condicional atômico na entrada e na saída, `FOR UPDATE` no ajuste, `CHECK` no banco | Validar em Java (perda de atualização), lock otimista (falhas sob disputa), `SERIALIZABLE` (custo em tudo) |
| 3 | Idempotência | Duplo clique ou nova tentativa de rede duplicariam a movimentação | `Idempotency-Key` obrigatória, hash do corpo, advisory lock e `UNIQUE (usuário, chave)` | Deduplicar por conteúdo, que funde vendas iguais legítimas. Só desabilitar o botão, que não cobre a rede |
| 4 | Autenticação | Usuário desativado não pode continuar operando, e o token não pode ficar exposto a XSS | Access token JWT de 15 min em memória, refresh opaco rotativo em cookie `HttpOnly`, perfil relido do banco | JWT com perfil dentro, sessão HTTP com CSRF, token em `localStorage`, provedor externo |
| 5 | Ajuste por contagem | O saldo pode mudar entre a consulta e o envio de um ajuste | O usuário informa a quantidade contada, e o servidor calcula a diferença sob `FOR UPDATE` | Ajuste por variação, que transfere a conta e a corrida ao usuário |
| 6 | Auditoria | Saber quem mudou o quê nos cadastros, sem perder registro | Registro na mesma transação, só com os campos alterados, imutável | Hibernate Envers (estado completo, sem intenção), triggers (sem o usuário da aplicação), eventos assíncronos (só eventualmente consistente) |
| 7 | Quantidades e dinheiro | Produtos a granel e custos unitários fracionários | `NUMERIC(14,3)` e `NUMERIC(19,4)`, `BigDecimal` com `compareTo`, unidade que sabe se aceita fração | Só inteiros, menor unidade inteira, centavos em `long`, biblioteca Money |
| 8 | Valor do estoque | Valorizar o estoque sem abrir o escopo do custo médio | Saldo × preço de custo do cadastro, rotulado como estimativa. A compra grava o custo unitário para o futuro | Custo médio ponderado já na v1, atualizar o custo pela última compra |
| 9 | Padrão de erros | O frontend precisa reagir ao tipo de erro, não ao texto | Problem Details (RFC 9457) com `type` estável por problema | Formato próprio, só o status HTTP |
| 10 | Persistência | Convenções coerentes de chave, data, exclusão e esquema | `BIGINT` identity, `timestamptz` em UTC, sem exclusão física, Flyway e `ddl-auto=validate` | UUID como chave, `ddl-auto=update`, soft delete com `deleted_at` |
| 11 | Evento de auditoria | Auditar sem que `audit` dependa de cada cadastro | Um único `AuditEvent` genérico em `shared`, autor lido do contexto de segurança | Um evento por cadastro, autor dentro do evento, eventos de entidade do JPA |
| 12 | Desempenho sob carga | O painel passou de 1 s no p95 com 20 usuários e 1 milhão de movimentações | Índice de cobertura (V11) e publicação honesta do resultado, com a causa medida | Afrouxar a meta ou a carga, tabela de agregados que aumentaria a contenção nas escritas |
| 13 | Aplicação web | Sessão segura que sobrevive ao recarregamento, várias abas, reenvio sem duplicar | Angular com Material, mesma origem, cookie de sessão, renovação com trava entre abas, chave por intenção | Token em `sessionStorage`, origens separadas com CORS, NgRx, cliente gerado do OpenAPI, Cypress |
| 14 | Contêineres | Subir tudo com um comando, sem Java ou Node instalados e sem segredo versionado | Compose com nginx como proxy de mesma origem, imagens em estágios, sem root, `.env` fora do Git | Spring servindo a web, Buildpacks, Jib, imagens distroless, testes dentro do `docker build` |

## Testes

A estratégia segue a pirâmide: muitos testes rápidos de regra, testes de integração contra o banco real e poucos fluxos de ponta a ponta.

| Camada | Ferramenta | O que prova |
| ------ | ---------- | ----------- |
| Regra de negócio | JUnit 6, escrito antes do código (TDD) | Validações, cálculos e transições de estado |
| Integração e API | Spring Boot Test, MockMvc e **PostgreSQL real via Testcontainers** | Cada endpoint no caminho feliz, validação (`400`), autorização por perfil (`401`/`403`) e regra violada (`409`/`422`) |
| Concorrência | `ExecutorService` com `CountDownLatch` disparando requisições ao mesmo tempo | CT-01 a CT-15: saldo final, número de movimentações, cadeia de saldo anterior e posterior, sessões, último admin, árvore de categorias, CNPJ único, edição com a mesma versão, painel coerente durante escritas |
| Contrato | Testes sobre a matriz de permissões e o OpenAPI | Todo endpoint tem linha na matriz do PRD e documentação coerente, com perfis e respostas de erro |
| Arquitetura | Spring Modulith | Nenhum módulo usa o `internal/` de outro, e não há ciclos |
| Carga | k6 com 20 usuários e massa de 1 milhão de movimentações | Metas de tempo de resposta e 8 invariantes do banco conferidos por SQL depois da carga |
| Aplicação web | Vitest com respostas HTTP simuladas | Componentes, sessão, interceptor, intenção de idempotência, formatação e guardas |
| Ponta a ponta | Playwright (Chromium) contra API e banco descartáveis | Fluxos de cada perfil, duas abas, rede cortada, edição concorrente e fluxos só com o teclado. A mesma suíte roda contra o `ng serve` e contra as imagens do compose, pelo nginx |

Algumas regras valem para todas as camadas:

- **Banco real, nunca em memória**, porque a semântica de locks do PostgreSQL é justamente o que se testa.
- **Prova inversa dos locks.** Cada trava foi removida temporariamente para confirmar que o teste de concorrência correspondente falha.
- **Todo bug corrigido ganha um teste de regressão**, e nenhum teste é afrouxado para passar.
- **CI** com três workflows: `./mvnw verify` no backend, `ng test` e `ng build` no frontend, e a construção das duas imagens Docker.
