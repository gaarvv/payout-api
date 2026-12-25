# The live demo: the app and its own PostgreSQL in one container, so it runs on a single free server.
# Everything is wiped whenever the container restarts. That suits a demo with pretend money, and nothing else.
# To run the project normally, use compose.yaml in the folder above.

FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN ./mvnw -q -B dependency:go-offline
COPY src src
RUN ./mvnw -q -B package -DskipTests
RUN java -Djarmode=tools -jar target/payout-api.jar extract --destination /extracted

FROM postgres:17-alpine
COPY --from=eclipse-temurin:21-jre-alpine /opt/java/openjdk /opt/java/openjdk
COPY --from=build --chown=postgres /extracted /app
COPY --chown=postgres demo/start.sh /app/start.sh
ENV PATH=/opt/java/openjdk/bin:$PATH PGDATA=/app/data \
    JAVA_OPTS="-XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xmx160m -Xss512k -XX:SharedArchiveFile=/app/app.jsa"
USER postgres
WORKDIR /app
# Creates the database, then starts the app once so later starts can reuse its loaded classes and are much faster.
RUN initdb -U payouts --auth=trust > /dev/null && sh start.sh prepare
EXPOSE 8080
CMD ["sh", "start.sh"]
