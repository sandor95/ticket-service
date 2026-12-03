package hu.otp.ticket.service.system;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestWatcher;

// NOTE: a failed scenario keeps the logs of every running pod under target/system-logs
final class ContainerLogs implements TestWatcher {

    private static final Path DIRECTORY = Path.of("target", "system-logs");

    @Override
    public void testFailed(ExtensionContext context, Throwable cause) {
        List<ServiceContainer> pods = List.of(Landscape.CORE_A, Landscape.CORE_B, Landscape.PARTNER_A, Landscape.PARTNER_B,
                                              Landscape.TICKET_A, Landscape.TICKET_B, Landscape.MAIN, Landscape.JOURNAL);
        for (ServiceContainer pod : pods) {
            if (pod.isCreated()) {
                write(context.getRequiredTestMethod().getName() + "-" + pod.alias() + ".log", pod.getLogs());
            }
        }
    }

    private static void write(String name, String content) {
        try {
            Files.createDirectories(DIRECTORY);
            Files.writeString(DIRECTORY.resolve(name), content, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot write " + name, ex);
        }
    }
}
