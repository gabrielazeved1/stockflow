# syntax=docker/dockerfile:1

# construção: jdk e maven ficam só neste estágio, a imagem final leva só a jre
FROM eclipse-temurin:21.0.13.1_2-jdk-alpine AS build
WORKDIR /workspace

# wrapper e pom antes do código: as dependências ficam numa camada que só muda quando o pom muda
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN ./mvnw -q -B dependency:go-offline

COPY src/main/ src/main/
# os testes rodam antes, no verify e no ci, porque o testcontainers precisa do docker do host
RUN ./mvnw -q -B package -Dmaven.test.skip=true \
    && cp target/stockflow-api-*.jar application.jar \
    && java -Djarmode=tools -jar application.jar extract --layers --destination extracted

# execução
FROM eclipse-temurin:21.0.13.1_2-jre-alpine
RUN addgroup -S -g 10001 stockflow && adduser -S -D -H -u 10001 -G stockflow stockflow
WORKDIR /app

# da camada que menos muda para a que mais muda, para uma mudança no código trocar só a última
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=90s --retries=5 \
    CMD wget -q -O /dev/null http://localhost:8080/actuator/health || exit 1

# o heap acompanha o limite do contêiner, e sem memória o processo cai para o compose reiniciar
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-Duser.timezone=UTC", "-jar", "application.jar"]
