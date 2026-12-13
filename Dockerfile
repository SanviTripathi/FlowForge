FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app

COPY flowforge/pom.xml ./pom.xml
COPY flowforge/src ./src

RUN mvn -q package dependency:copy-dependencies

FROM eclipse-temurin:17-jre
WORKDIR /app

COPY --from=build /app/target/classes ./classes
COPY --from=build /app/target/dependency ./dependency

EXPOSE 8080

CMD ["sh", "-c", "java -cp 'classes:dependency/*' com.flowforge.api.FlowForgeServer"]