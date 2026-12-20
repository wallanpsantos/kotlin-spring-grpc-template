# syntax=docker/dockerfile:1

# ==============================================================================
# Stage 1: Build e extração de camadas do Spring Boot 4.2 (Java 25 LTS)
# ==============================================================================
FROM eclipse-temurin:25-jdk-noble AS builder

WORKDIR /workspace

# Copia definição de build e Gradle Wrapper para aproveitar cache de dependências
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle/wrapper/ gradle/wrapper/

# Garante final de linha LF e permissão de execução no script gradlew
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew

# Copia código-fonte, contratos Protobuf e recursos da aplicação
COPY src/ src/

# Gera o fat JAR executável sem rodar testes (suíte validada previamente no CI)
RUN ./gradlew bootJar --no-daemon -x test

# Remove o plain JAR e extrai as camadas com launcher do Spring Boot 4.2
RUN rm -f build/libs/*-plain.jar \
    && java -Djarmode=tools -jar build/libs/*.jar extract --layers --launcher --destination /workspace/extracted

# ==============================================================================
# Stage 2: Runtime mínimo não-root
# ==============================================================================
FROM eclipse-temurin:25-jre-noble AS runtime

# Cria grupo e usuário não-root dedicados para execução segura em container
RUN groupadd --system --gid 10001 appuser \
    && useradd --system --uid 10001 --gid appuser --home-dir /app --shell /sbin/nologin appuser

WORKDIR /app

# Copia camadas em ordem crescente de frequência de alteração
COPY --from=builder --chown=appuser:appuser /workspace/extracted/dependencies/ ./
COPY --from=builder --chown=appuser:appuser /workspace/extracted/spring-boot-loader/ ./
COPY --from=builder --chown=appuser:appuser /workspace/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=appuser:appuser /workspace/extracted/application/ ./

USER 10001:10001

# Portas padrão da aplicação: HTTP REST (8080) e gRPC HTTP/2 (9090)
EXPOSE 8080 9090

ENV SPRING_PROFILES_ACTIVE=prod
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
