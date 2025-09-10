FROM gradle:8-jdk21-alpine as build
WORKDIR /myapp-kotlin
COPY build.gradle.kts build.gradle.kts
COPY gradle.properties gradle.properties
COPY settings.gradle settings.gradle
COPY src src
COPY conf conf
RUN gradle shadowJar

FROM eclipse-temurin:21-jre-alpine
WORKDIR /myapp-kotlin
COPY --from=build /myapp-kotlin/build/libs/myapp-kotlin-all.jar app.jar
COPY conf conf
EXPOSE 8080
CMD ["java", "-jar", "app.jar"]
