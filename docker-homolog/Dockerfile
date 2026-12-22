# Imagem do vip-ia em homologação: usa o JAR já gerado pelo GitHub Actions e enviado para esta pasta.
FROM eclipse-temurin:25-jre-alpine
RUN addgroup -S app && adduser -S app -G app
COPY vip-ia-0.0.1-SNAPSHOT.jar /app/vip-ia.jar
USER app
EXPOSE 8083
# JAVA_OPTS vem do compose; o cache da busca semântica usa até 1 GB do heap.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/vip-ia.jar"]
