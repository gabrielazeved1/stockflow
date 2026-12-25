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
- **Monólito modular** com fronteiras verificadas por teste.

Detalhes e justificativas em [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Como executar

Pré-requisitos: Java 21 e Docker.

```bash
cd backend
export STOCKFLOW_ADMIN_EMAIL=admin@stockflow.local   # primeiro ADMIN, criado na subida
export STOCKFLOW_ADMIN_PASSWORD='<sua senha>'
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
- [ ] Autenticação e controle de acesso por perfil
- [ ] Produtos, categorias, fornecedores e auditoria
- [ ] Dashboard e teste de carga
- [ ] Frontend Angular
- [ ] Docker Compose completo e deploy
