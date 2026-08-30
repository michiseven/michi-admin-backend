FROM gradle:9.4.1-jdk21 AS build
WORKDIR /app

COPY gradle gradle
COPY gradlew gradlew
COPY build.gradle.kts settings.gradle.kts ./
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon
COPY src src
RUN ./gradlew installDist --no-daemon

FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app
ENV APP_ENV=production ADMIN_HOST=0.0.0.0 ADMIN_PORT=4100

COPY --from=build /app/build/install/michi-backend ./
USER 1000
EXPOSE 4100
CMD ["./bin/michi-backend"]
