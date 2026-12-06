# ---------- Stage 1: build the jar ----------
FROM eclipse-temurin:21-jdk AS build
WORKDIR /build

# Copy only the files needed to download dependencies.
# While pom.xml does not change, Docker reuses this cached layer.
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw dependency:go-offline

# Now the source code (changes often, so it comes after dependencies)
COPY src src
RUN ./mvnw -DskipTests package

# ---------- Stage 2: split the jar into layers ----------
FROM eclipse-temurin:21-jre AS extract
WORKDIR /extract
COPY --from=build /build/target/*.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --destination extracted

# ---------- Stage 3: final small image ----------
FROM eclipse-temurin:21-jre
WORKDIR /application

# Run as a normal user, not root
RUN groupadd --system app && useradd --system --gid app app
USER app

# Rarely changing layers first, the application code last
COPY --from=extract /extract/extracted/dependencies/ ./
COPY --from=extract /extract/extracted/spring-boot-loader/ ./
COPY --from=extract /extract/extracted/snapshot-dependencies/ ./
COPY --from=extract /extract/extracted/application/ ./

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]