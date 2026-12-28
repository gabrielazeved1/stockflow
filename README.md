# StockFlow

Sistema de gestão de estoque para varejo, com rastreabilidade de movimentações, controle de acesso por perfil e consistência sob operações concorrentes.

## Stack

| Camada | Tecnologia |
| ------ | ---------- |
| Backend | Java 21, Spring Boot 4.2, Spring Security, Spring Data JPA, Spring Modulith |
| Banco de dados | PostgreSQL 18, Flyway |
| Frontend | Angular, TypeScript |
| Testes | JUnit, Testcontainers |
| Infraestrutura | Docker Compose, GitHub Actions |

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

Detalhes e justificativas em [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Como executar

Pré-requisitos: Java 21 e Docker.

```bash
cd backend
export STOCKFLOW_JWT_SECRET="$(openssl rand -base64 48)"   # obrigatório, mínimo de 32 caracteres
export STOCKFLOW_ADMIN_EMAIL=admin@stockflow.local         # primeiro ADMIN, criado na subida
export STOCKFLOW_ADMIN_PASSWORD='<sua senha, de 10 caracteres a 72 bytes>'
./mvnw spring-boot:run   # sobe o PostgreSQL (porta 5433) e a API (porta 8080)
./mvnw verify            # build e testes
```

- Health check: <http://localhost:8080/actuator/health>
- Documentação da API: <http://localhost:8080/swagger-ui.html>
- Painel: `GET /api/v1/dashboard` (ADMIN e MANAGER), com `from` e `to` opcionais e período padrão de 30 dias

## Desempenho

Medição com 1 milhão de movimentações, 20 mil produtos, 200 categorias, 500 fornecedores e 50 usuários, com 20 usuários virtuais por 3 minutos (4 de saída concorrente sobre 5 produtos com 200 unidades cada). Três rodadas seguidas no mesmo banco, em 28/12/2026. A coluna do p95 traz as três rodadas e a situação usa a **pior** delas.

| Grupo | Meta p95 | p95 por rodada | Pior | Erros | Vazão (req/s) | Situação |
| ----- | -------- | -------------- | ---- | ----- | ------------- | -------- |
| Consultas (listagens, busca, saldo) | 500 ms | 440, 367 e 491 ms | 491 ms | 0% | 22 a 26 | atendida |
| Escritas (cadastro e entradas) | 800 ms | 185, 167 e 243 ms | 243 ms | 0% | 23 a 29 | atendida |
| Painel | 1000 ms | 1194, 1181 e 1564 ms | 1564 ms | 0% | 2,3 a 3 | **não atendida** |
| Saídas concorrentes | sem meta | 213, 201 e 277 ms | 277 ms | 0% | 12 a 14 | só publicado |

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
- [ ] Frontend Angular
- [ ] Docker Compose completo e deploy
