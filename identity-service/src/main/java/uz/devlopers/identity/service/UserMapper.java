package uz.devlopers.identity.service;

import java.util.EnumSet;
import org.springframework.stereotype.Component;
import uz.devlopers.identity.dto.UserResponse;
import uz.devlopers.identity.entity.User;

@Component
public class UserMapper {

    public UserResponse toResponse(User user) {
        return new UserResponse(user.getId(), user.getEmail(), EnumSet.copyOf(user.getRoles()), user.getStatus(),
                user.isMustChangePassword(), user.getCreatedAt());
    }
}
