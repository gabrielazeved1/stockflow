# StockFlow

Sistema de gestão de estoque para varejo, com rastreabilidade de movimentações, controle de acesso por perfil e consistência sob operações concorrentes.

## O que faz

Uma loja registra entradas, saídas e ajustes de estoque, e cada movimentação guarda quem fez, quando, o saldo anterior e o posterior. Três perfis usam o sistema:

| Perfil        | O que faz                                                                                                 |
| ------------- | --------------------------------------------------------------------------------------------------------- |
| Operador      | Consulta o estoque e registra entradas e saídas. Entra direto na tela de Estoque                          |
| Gerente       | Tudo do operador, mais ajustes por contagem, produtos, categorias, fornecedores e o painel de indicadores |
| Administrador | Tudo do gerente, mais usuários e a consulta da auditoria                                                  |

Produtos podem ser vendidos por unidade ou a granel (quilo, litro, metro, com até 3 casas). Os valores têm até 4 casas, para custos unitários fracionários.

## Stack

| Camada         | Tecnologia                                                                    |
| -------------- | ----------------------------------------------------------------------------- |
| Backend        | Java 21, Spring Boot 4.2, Spring Security, Spring Data JPA, Spring Modulith   |
| Banco de dados | PostgreSQL 18, Flyway                                                         |
| Frontend       | Angular 22 (sem zone.js, com _signals_), TypeScript estrito, Angular Material |
| Testes         | JUnit 6, Testcontainers, Vitest, Playwright, k6                               |
| Infraestrutura | Docker Compose, nginx, GitHub Actions                                         |

## Destaques técnicos

- **Saldo nunca negativo sob concorrência:** UPDATE condicional atômico + `CHECK` no PostgreSQL.
- **Idempotência:** reenvios não duplicam movimentações, nem quando chegam em paralelo.
- **Livro-razão imutável:** saldo separado do histórico, sem edição ou exclusão de movimentações.
- **Sessão sem estado no acesso e com rotação na renovação:** o perfil e o status do usuário são lidos do banco a cada requisição, e a reutilização de uma credencial de renovação revoga todas as sessões do usuário.
- **Último administrador protegido sob concorrência:** dois ADMINs se desativando ao mesmo tempo não zeram os administradores ativos.
- **Cadastros consistentes sob concorrência:** categoria, fornecedor e produto se travam em ordem fixa, e a edição simultânea resulta em `409` e não em perda de dados.
- **Auditoria atômica:** o registro nasce na mesma transação da alteração e a tabela é imutável por trigger.
- **Painel com leitura coerente:** os indicadores saem de um único instantâneo do banco, então saldo e movimentações nunca discordam entre si, mesmo com escritas simultâneas (CT-15).
- **API documentada por teste:** cada operação tem resumo, perfis permitidos, exemplos e respostas de erro, e um teste reprova endpoint novo sem documentação.
- **Monólito modular** com fronteiras verificadas por teste.
- **Sessão segura no navegador:** o token de acesso fica só em memória, recarregar a página não pede senha, várias abas renovam a sessão sem se atropelar e sair numa aba sai de todas.
- **Reenvio sem duplicar na tela:** se a rede cair depois de o servidor gravar, o reenvio pelo botão não duplica a saída, e duas vendas iguais seguidas continuam sendo duas.
- **Acessível pelo teclado:** atalho para o conteúdo, foco visível e fluxos completos testados sem mouse.
- **Stack em contêineres endurecidos:** imagens em estágios, sem root, com sistema de arquivos só de leitura, banco numa rede sem saída e segredos fora do Git.

Detalhes e justificativas em [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), que inclui as 14 decisões técnicas com as alternativas descartadas.

## Como executar

### Com Docker (caminho principal)

Pré-requisito: só o Docker. Não é preciso instalar Java nem Node.

```bash
cp .env.example .env     # preencha as quatro variáveis, o arquivo fica fora do git
docker compose up --build
```

Abra <http://localhost:8080> e entre com o `STOCKFLOW_ADMIN_EMAIL` e a `STOCKFLOW_ADMIN_PASSWORD` do `.env`. O administrador é criado na primeira subida, e a partir dele se cadastram os outros usuários, as categorias e os produtos.

- O compose sobe o PostgreSQL, a API e a aplicação web servida pelo nginx, cada um esperando o anterior ficar saudável. A primeira construção leva alguns minutos, e as seguintes reaproveitam o cache.
- Documentação da API: <http://localhost:8080/swagger-ui.html>.
- Só a porta da aplicação é publicada, e só em `localhost`. Para usar outra porta, defina `STOCKFLOW_WEB_PORT` no `.env`.
- `docker compose down` para tudo e mantém os dados no volume. `docker compose down -v` apaga os dados.

Para ver as telas com dados, rode com a stack no ar:

```bash
scripts/demo-data.sh
```

O script cria, pela própria API, um gerente e um operador, 7 categorias, 3 fornecedores, 10 produtos (alguns a granel) e as movimentações de abertura: compras, vendas, perda, avaria, devolução e um ajuste por contagem. Três produtos ficam abaixo do mínimo. Os novos usuários são `gerente@stockflow.local` e `operador@stockflow.local`, com a mesma senha do admin. O script só fala com o `localhost` e recusa um banco que já tenha produtos.

### Modo de desenvolvimento

Pré-requisitos: Java 21, Node 26 e Docker.

```bash
# terminal 1: api na porta 8080, com o postgresql do backend/compose.yaml (porta 5433)
cd backend
export STOCKFLOW_JWT_SECRET="$(openssl rand -base64 48)"   # obrigatório, mínimo de 32 caracteres
export STOCKFLOW_ADMIN_EMAIL=admin@stockflow.local         # primeiro ADMIN, criado na subida
export STOCKFLOW_ADMIN_PASSWORD='<sua senha, de 10 caracteres a 72 bytes>'
./mvnw spring-boot:run

# terminal 2: aplicação web em http://localhost:4200, que encaminha /api para a porta 8080
cd frontend
npm ci
npx ng serve
```

- Health check da API: <http://localhost:8080/actuator/health>
- Documentação da API: <http://localhost:8080/swagger-ui.html>

## Testes

| Tipo                                 | O que cobre                                                                                                                                                                                                 | Como rodar                                 | Números                                                                                                        |
| ------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------ | -------------------------------------------------------------------------------------------------------------- |
| Unitários e de integração do backend | Regras de negócio (TDD) e cada endpoint contra **PostgreSQL real via Testcontainers**: caminho feliz, validação (`400`), autorização por perfil (`401`/`403`) e regra violada (`409`/`422`)                 | `cd backend && ./mvnw verify`              | 1004 testes, 0 falhas                                                                                          |
| Concorrência                         | CT-01 a CT-15: requisições disparadas ao mesmo tempo, conferindo saldo final, número de movimentações, cadeia de saldos, sessões, último admin, categorias, CNPJ único, edição simultânea e painel coerente | parte do `verify`                          | 15 cenários em 107 testes. Cada lock foi removido temporariamente para provar que o teste correspondente falha |
| Contrato                             | Matriz de permissões do PRD por endpoint e por perfil, e documentação OpenAPI completa em toda operação                                                                                                     | parte do `verify`                          | Endpoint novo sem linha na matriz ou sem documentação reprova o build                                          |
| Modularidade                         | Spring Modulith: nenhum módulo usa o `internal/` de outro, sem ciclos                                                                                                                                       | parte do `verify`                          | 7 módulos                                                                                                      |
| Carga                                | k6 com 20 usuários virtuais sobre 1 milhão de movimentações, mais 8 verificações de integridade do banco                                                                                                    | `backend/perf/run.sh`                      | Ver [Desempenho](#desempenho)                                                                                  |
| Aplicação web                        | Vitest com respostas HTTP simuladas: telas, sessão, interceptor, intenção de idempotência, formatação, guardas e acessibilidade                                                                             | `cd frontend && npx ng test --watch=false` | 382 testes em 42 arquivos                                                                                      |
| Ponta a ponta                        | Playwright (Chromium) contra API e banco descartáveis: fluxos de cada perfil, duas abas, rede cortada, edição concorrente e quatro fluxos só com o teclado                                                  | `cd frontend && e2e/run.sh`                | 31 cenários, cerca de 1 minuto                                                                                 |
| Ponta a ponta nas imagens            | A mesma suíte contra a stack do compose, pelo nginx, mais cabeçalhos de segurança e de cache, rota funda e contêineres sem root                                                                             | `cd frontend && e2e/run.sh --compose`      | 31 cenários, cerca de 1 min 30 s com a subida                                                                  |

**Total: 1.417 testes automatizados**, todos verdes:

| Suíte                                                                        | Testes |
| ---------------------------------------------------------------------------- | ------ |
| Backend (`./mvnw verify`), dos quais 107 de concorrência e 2 de modularidade | 1.004  |
| Aplicação web (Vitest)                                                       | 382    |
| Ponta a ponta (Playwright)                                                   | 31     |

A soma não conta duas vezes a suíte de ponta a ponta, que roda também contra as imagens do compose. Também ficam fora o teste de carga com k6 e a medição das telas, porque são medições, e não testes de passa ou falha.

Os scripts de ponta a ponta sobem tudo num ambiente descartável, com segredos gerados a cada rodada, e derrubam tudo no fim.

O CI tem três workflows: `./mvnw verify` no backend, testes e build da aplicação web, e a construção das duas imagens Docker.

## Desempenho

Medição com 1 milhão de movimentações, 20 mil produtos, 200 categorias, 500 fornecedores e 50 usuários, com 20 usuários virtuais por 3 minutos (4 de saída concorrente sobre 5 produtos com 200 unidades cada). Três rodadas seguidas no mesmo banco, em 28/12/2026. A coluna do p95 traz as três rodadas e a situação usa a **pior** delas.

| Grupo                               | Meta p95 | p95 por rodada       | Pior    | Erros | Vazão (req/s) | Situação         |
| ----------------------------------- | -------- | -------------------- | ------- | ----- | ------------- | ---------------- |
| Consultas (listagens, busca, saldo) | 500 ms   | 440, 367 e 491 ms    | 491 ms  | 0%    | 22 a 26       | atendida         |
| Escritas (cadastro e entradas)      | 800 ms   | 185, 167 e 243 ms    | 243 ms  | 0%    | 23 a 29       | atendida         |
| Painel                              | 1000 ms  | 1194, 1181 e 1564 ms | 1564 ms | 0%    | 2,3 a 3       | **não atendida** |
| Saídas concorrentes                 | sem meta | 213, 201 e 277 ms    | 277 ms  | 0%    | 12 a 14       | só publicado     |

Saídas concorrentes: 356, 329 e 336 saídas registradas e 2401, 2568 e 2165 recusadas por saldo insuficiente (`422`). Os 5 produtos terminaram com saldo 0, nunca negativo, o número de movimentações no banco igualou o de respostas `201` em cada rodada, e as 8 verificações de integridade (saldo, cadeia de saldos, regras de fornecedor, hierarquia, CNPJ e unicidade) deram zero violações. Nenhuma resposta `5xx`.

**Meta do painel não atendida.** Isolado, o painel responde em cerca de 110 ms. Com 20 usuários simultâneos o PostgreSQL esgota a CPU da máquina: a contagem das listagens e as agregações do período percorrem o milhão de movimentações. O índice de cobertura da migração V11 reduziu o painel de 2,1 a 2,4 s para 1,2 a 1,6 s e levou as consultas para dentro da meta (antes 554 a 661 ms). Decidiu-se publicar o resultado como está. Um cache de poucos segundos no painel resolveria, mas faria os dados chegarem com atraso, e por isso fica como melhoria possível e não aplicada.

**Ambiente.** MacBook Air (8 núcleos, 8 GiB), Java 21.0.7, PostgreSQL 18.7 em Docker (VM de 4 CPUs e 2 GiB), k6 2.4.0 e API com `-Xmx512m`, **tudo na mesma máquina**. Isso faz os números serem conservadores: o k6, a API e o banco disputam CPU entre si.

Para repetir (precisa de Java 21, Docker, `psql` e [k6](https://k6.io/docs/get-started/installation/)), a partir da raiz do repositório:

```bash
docker run -d --name stockflow-perf -e POSTGRES_PASSWORD=perf -e POSTGRES_DB=stockflow -p 5545:5432 \
  postgres:18-alpine -c shared_buffers=256MB
cd backend
./mvnw -q -DskipTests package
export STOCKFLOW_JWT_SECRET="$(openssl rand -base64 48)"
export STOCKFLOW_ADMIN_EMAIL=admin@stockflow.local STOCKFLOW_ADMIN_PASSWORD='<10 a 72 caracteres>'
java -Xmx512m -Duser.timezone=UTC -jar target/stockflow-api-0.0.1-SNAPSHOT.jar \
  --spring.docker.compose.enabled=false --server.port=8089 \
  --spring.datasource.url=jdbc:postgresql://localhost:5545/stockflow \
  --spring.datasource.username=postgres --spring.datasource.password=perf &

# com a API no ar (o Flyway já criou o esquema), gere a massa e rode a carga
export DATABASE_URL=postgresql://postgres:perf@localhost:5545/stockflow
export STOCKFLOW_REF_PASSWORD='<10 caracteres ou mais>'
perf/seed.sh      # cerca de 1 a 2 minutos, só roda contra banco local
perf/run.sh       # 3 minutos por padrão (LOAD_DURATION=20s para uma fumaça)
```

O `run.sh` imprime a tabela por grupo, confere a integridade do banco e sai com código diferente de zero se alguma meta ou verificação falhar. Os resultados completos ficam em `backend/perf/results/`.

### Na tela

Com a mesma massa de 1 milhão de movimentações e um usuário por vez, cada tela mostra os dados entre 106 e 210 ms (mediana de 5 rodadas), e o pior caso foi de 235 ms, ao recarregar o Dashboard. A meta era 2 s. A mesma medição conferiu 8 números da tela contra o JSON da API, como o valor do estoque, um saldo em quilo com 3 casas e preços com 4 casas, e todos bateram, sem casa perdida.

## Boas práticas

- **TDD nas regras de negócio:** o teste nasce antes do código e precisa falhar primeiro. Todo bug corrigido ganha um teste de regressão, e nenhum teste é afrouxado para passar.
- **Decisões registradas:** cada decisão difícil de desfazer virou um ADR com contexto, alternativas e consequências, resumidos no [ARCHITECTURE.md](docs/ARCHITECTURE.md#decisões).
- **Desenvolvido com apoio de IA, guiado por especificação:** usei o [Spec Kit](https://github.com/github/spec-kit), o kit do GitHub para desenvolvimento guiado por especificação. Cada fase passou por especificar, esclarecer ambiguidades, planejar, quebrar em tarefas, analisar a consistência e só então implementar. As decisões de arquitetura, a revisão do código e a validação por testes foram feitas por mim. As especificações e os planos ficaram locais, e as decisões estão resumidas no [ARCHITECTURE.md](docs/ARCHITECTURE.md#decisões).
- **Resultados publicados como medidos:** a meta do painel sob carga não foi atendida, e o README mostra o número real e a causa em vez de afrouxar a meta.
- **Commits pequenos** em Conventional Commits, um por mudança lógica.
- **Nenhum segredo no repositório:** a API não sobe sem o segredo do JWT, o compose recusa subir sem o `.env`, e os testes geram segredos a cada rodada.
- **Imagens Docker** em estágios, com versões fixadas, sem root e com verificação de saúde. O CI constrói as imagens a cada mudança.

## Progresso

- [x] Especificação, regras de negócio e decisões de arquitetura
- [x] Fundação do backend: Spring Boot, Flyway, Testcontainers, Spring Modulith e CI
- [x] Núcleo de estoque: saldo, entradas, saídas, ajustes e testes de concorrência
  - Entradas, saídas e ajustes por contagem com idempotência obrigatória
  - Consulta de saldo com filtro de estoque baixo e histórico paginado com filtros
  - Cadastro mínimo de produto e desativação só com saldo zero
  - Cenários de concorrência CT-01 a CT-07 com requisições HTTP simultâneas
  - Autenticação HTTP Basic provisória, com perfis aplicados no backend
- [x] Autenticação e controle de acesso por perfil
  - Login, renovação com rotação e logout, com o token de acesso em Bearer e a renovação em cookie `HttpOnly`
  - Detecção de reutilização da credencial de renovação, inclusive com requisições simultâneas (CT-09)
  - Matriz de permissões testada por endpoint e por perfil, com teste que impede endpoint novo sem linha na matriz
  - Cadastro, edição, ativação e desativação de usuários, com a regra do último ADMIN sob concorrência (CT-08)
  - Consulta dos próprios dados e troca da própria senha, que revoga as sessões abertas
- [x] Cadastros e auditoria
  - Categorias em dois níveis, com nome único entre irmãs e sem produto ou subcategoria ativa sob categoria inativa (CT-10 e CT-11)
  - Produto completo (descrição, categoria, preços, quantidade mínima), edição com `version`, listagem e busca por nome sem acento ou SKU exato
  - Fornecedores com CNPJ validado pelos dígitos verificadores e único, sob concorrência (CT-13)
  - Compra e devolução ao fornecedor exigem fornecedor ativo (RN18), inclusive contra a desativação simultânea (CT-12)
  - Lock otimista nos cadastros: duas edições com a mesma versão nunca se sobrescrevem (CT-14)
  - Log de auditoria síncrono e imutável de produtos, categorias, fornecedores e usuários, consultável só pelo ADMIN, sem senha nem hash em nenhum registro
  - 758 testes verdes em `./mvnw verify`
- [x] Dashboard, documentação da API e teste de carga
  - `GET /api/v1/dashboard` com produtos ativos, valor estimado do estoque, estoque baixo, últimas movimentações, top 10 e resumo por motivo, de um instantâneo único (CT-15)
  - Documentação revisada: exemplos, perfis por operação, `Idempotency-Key` e catálogo de erros, guardada por teste
  - Massa de referência de 1 milhão de movimentações, gerada só em banco local e conferida por 8 verificações de integridade
  - Teste de carga com k6: consultas e escritas dentro da meta, saídas concorrentes íntegras, **painel acima de 1 s** (resultado acima)
  - 998 testes verdes em `./mvnw verify`
- [x] Frontend Angular
  - Login, sessão restaurada ao recarregar, renovação única entre abas e saída em todas as abas
  - Estoque, movimentações (entrada, saída e ajuste por contagem) e histórico com filtros, com chave de idempotência por intenção
  - Produtos, categorias em árvore e fornecedores, com conflito de edição e erros do servidor no campo certo
  - Dashboard, usuários, auditoria e troca da própria senha
  - Menu e telas por perfil, acessibilidade pelo teclado e título por tela
  - API com campos de leitura para a tela (nomes de produto e de autor) e cookie de renovação que vale até fechar o navegador
  - 382 testes Vitest e 31 cenários de ponta a ponta com Playwright
- [x] Docker Compose completo
  - `compose.yaml` na raiz com PostgreSQL, API e aplicação web atrás do nginx, numa origem só
  - Imagens em estágios, sem root, com sistema de arquivos só de leitura e verificação de saúde
  - Suíte de ponta a ponta verde contra as imagens, e construção das imagens no CI
