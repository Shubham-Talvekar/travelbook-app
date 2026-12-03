FROM eclipse-temurin:17-jre
RUN apt-get update && \
    apt-get upgrade -y && \
    rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY target/travelbook-1.0.0.jar app.jar
USER 10001
EXPOSE 8080 8081
ENTRYPOINT ["java","-jar","app.jar"]
