# Один образ — один сервис. Команды выпуска:
#   docker build --build-arg SERVICE=repair-service -t clinic-repair:1.0.0 .
#   docker build --build-arg SERVICE=notify-service -t clinic-notify:1.0.0 .
#   docker build --build-arg SERVICE=gateway -t clinic-gateway:1.0.0 .
# Сначала запускают clinic-repair (он применяет миграции), затем clinic-notify, затем clinic-gateway.
# Пока GET /readyz не отвечает 200, на экземпляр не пускают сотрудников.
# Если новый экземпляр не готов, его останавливают и оставляют предыдущий тег, например 0.9.0.

FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY . .
RUN ./mvnw -q -DskipTests package

FROM eclipse-temurin:21-jre
ARG SERVICE=repair-service
WORKDIR /app
COPY --from=build /src/${SERVICE}/target/${SERVICE}.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
