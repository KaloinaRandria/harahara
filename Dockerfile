# ---------- Étape 1 : compilation du war ----------
# Plateforme de la machine qui construit : le war est le même pour toutes les architectures
FROM --platform=$BUILDPLATFORM eclipse-temurin:17-jdk AS build
WORKDIR /build

# Dépendances d'abord (mises en cache tant que le pom ne change pas)
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw -q -B dependency:go-offline

# Sources
COPY src src
RUN ./mvnw -q -B clean package -DskipTests

# War décompressé : lancé tel quel (java -jar sur le war), Tomcat relit en les décompressant
# les bibliothèques de WEB-INF/lib à chaque classe cherchée, ce qui fige un petit processeur
# plusieurs minutes au premier affichage des pages.
RUN mkdir /build/exploded && cd /build/exploded && jar -xf /build/target/harahara.war

# ---------- Étape 2 : exécution ----------
FROM eclipse-temurin:17-jre
WORKDIR /app

# Fuseau horaire de Madagascar (dates des documents, numérotation annuelle)
ENV TZ=Indian/Antananarivo

RUN groupadd --system harahara && useradd --system --gid harahara harahara \
    && mkdir -p /app/logs && chown -R harahara:harahara /app

COPY --from=build --chown=harahara:harahara /build/exploded /app/harahara

USER harahara
EXPOSE 8080

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -cp /app/harahara org.springframework.boot.loader.launch.WarLauncher"]
