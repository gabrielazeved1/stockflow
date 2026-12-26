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
- [ ] Dashboard e teste de carga
- [ ] Frontend Angular
- [ ] Docker Compose completo e deploy
