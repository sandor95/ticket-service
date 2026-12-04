package hu.otp.ticket.service.system;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.Ports;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;

// NOTE: one pod of a service: its packaged jar on a JRE image, reachable on the network by its alias
final class ServiceContainer extends GenericContainer<ServiceContainer> {

    private static final String JRE_IMAGE = "eclipse-temurin:25.0.5.1_2-jre-alpine";

    private static final Duration START_TIMEOUT = Duration.ofMinutes(3);

    private static final Map<String, ImageFromDockerfile> IMAGES = new ConcurrentHashMap<>();

    private final String alias;

    private final int port;

    ServiceContainer(String service, String alias, int port, Network network) {
        super(IMAGES.computeIfAbsent(service, ServiceContainer::image));
        this.alias = alias;
        this.port = port;
        withNetwork(network);
        withNetworkAliases(alias);
        withExposedPorts(port);
        withEnv("TZ", "Europe/Budapest");
        waitingFor(Wait.forHttp("/").forPort(port).forStatusCodeMatching(status -> true).withStartupTimeout(START_TIMEOUT));
    }

    // NOTE: a service without a web server: started when Spring Boot logs it
    ServiceContainer(String service, String alias, Network network) {
        super(IMAGES.computeIfAbsent(service, ServiceContainer::image));
        this.alias = alias;
        this.port = 0;
        withNetwork(network);
        withNetworkAliases(alias);
        withEnv("TZ", "Europe/Budapest");
        waitingFor(Wait.forLogMessage(".*Started .* in .* seconds.*", 1).withStartupTimeout(START_TIMEOUT));
    }

    ServiceContainer withArguments(Map<String, String> properties) {
        List<String> arguments = new ArrayList<>();
        properties.forEach((key, value) -> arguments.add("--" + key + "=" + value));
        return withCommand(arguments.toArray(String[]::new));
    }

    String alias() {
        return alias;
    }

    String internalUrl() {
        return "http://" + alias + ":" + port;
    }

    // NOTE: read again after every restart: a restarted container gets a new host port
    String url() {
        Ports.Binding[] bindings = getDockerClient().inspectContainerCmd(getContainerId()).exec().getNetworkSettings()
                                                    .getPorts().getBindings().get(ExposedPort.tcp(port));
        return "http://" + getHost() + ":" + bindings[0].getHostPortSpec();
    }

    // NOTE: SIGKILL: the instance dies without a shutdown hook, as a crashed pod
    void kill() {
        getDockerClient().killContainerCmd(getContainerId()).exec();
    }

    String ipAddress() {
        return getDockerClient().inspectContainerCmd(getContainerId()).exec().getNetworkSettings().getNetworks().values()
                                .iterator().next().getIpAddress();
    }

    void restart() {
        getDockerClient().startContainerCmd(getContainerId()).exec();
        Waits.until("restart of " + alias, START_TIMEOUT, this::answers);
    }

    boolean running() {
        return isCreated() && Boolean.TRUE.equals(getDockerClient().inspectContainerCmd(getContainerId()).exec().getState()
                                                                   .getRunning());
    }

    private boolean answers() {
        try (HttpClient client = HttpClient.newHttpClient()) {
            client.send(HttpRequest.newBuilder(URI.create(url() + "/")).timeout(Duration.ofSeconds(2)).build(),
                        HttpResponse.BodyHandlers.discarding());
            return true;
        } catch (IOException ex) {
            return false;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static ImageFromDockerfile image(String service) {
        Path jar = Path.of("..", service, "target", service + "-1.0-SNAPSHOT.jar");
        if (!Files.isRegularFile(jar)) {
            throw new IllegalStateException("Package the services first: " + jar.toAbsolutePath() + " is missing");
        }
        return new ImageFromDockerfile("ts-system-" + service, true)
                .withFileFromPath("app.jar", jar)
                .withDockerfileFromBuilder(builder -> builder.from(JRE_IMAGE)
                                                             .copy("app.jar", "/app.jar")
                                                             .entryPoint("java", "-jar", "/app.jar")
                                                             .build());
    }
}
