package hu.otp.ticket.service.core.api.persistentlayer;

import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@RequiredArgsConstructor
@Component
public class DeviceGateway {

    private final DeviceRepository repository;

    public boolean isDeviceAssignedToUser(@NotNull Long userId, @NotNull String deviceHash) {
        return repository.isDeviceAssignedToUser(userId, deviceHash);
    }
}