ARG JAVA_IMAGE=eclipse-temurin:25-jre-noble@sha256:e1f573688f5faf6da5726c0edc3a52bfd8b160f512532ba3aa5a37a79d5c9ffb
FROM ${JAVA_IMAGE}

RUN apt-get update \
    && apt-get install -y --no-install-recommends \
       ca-certificates curl fontconfig fonts-dejavu-core \
       tesseract-ocr tesseract-ocr-rus tesseract-ocr-eng \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 app \
    && useradd --uid 10001 --gid app --create-home app

WORKDIR /app
COPY --chown=10001:10001 target/dissertation-conclusions-0.0.1-SNAPSHOT.jar /app/app.jar

ENV SPRING_PROFILES_ACTIVE=postgres \
    SERVER_ADDRESS=0.0.0.0 \
    SERVER_PORT=8080 \
    DOCUMENTS_OCR_ENGINE=tesseract \
    DOCUMENTS_OCR_EXECUTABLE=/usr/bin/tesseract \
    OMP_THREAD_LIMIT=1 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70.0 -Djava.awt.headless=true"

USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=12 \
  CMD curl --fail --silent http://127.0.0.1:8080/actuator/health > /dev/null || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
