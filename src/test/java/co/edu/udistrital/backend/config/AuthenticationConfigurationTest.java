package co.edu.udistrital.backend.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import co.edu.udistrital.backend.model.Role;
import co.edu.udistrital.backend.model.User;
import co.edu.udistrital.backend.repository.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

class AuthenticationConfigurationTest {
    private final SecurityConfiguration config = new SecurityConfiguration();
    private final UserRepository repository = mock(UserRepository.class);

    private User user(boolean active, Role role) {
        var user = new User("Operador", "admin", config.passwordEncoder().encode("a-valid-password"), role);
        user.setActivo(active); return user;
    }

    @ParameterizedTest
    @EnumSource(Role.class)
    void authenticatesNormalizedUsernameWithSaltedPasswordAndExactRole(Role role) {
        User user = user(true, role);
        when(repository.findByUsuarioNormalizado("admin")).thenReturn(Optional.of(user));
        var manager = config.authenticationManager(config.authenticationProvider(config.userDetailsService(repository), config.passwordEncoder()));
        var authentication = manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(" ADMIN ", "a-valid-password"));
        assertEquals("admin", authentication.getName());
        assertTrue(authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals(role.name())));
        assertNotEquals("a-valid-password", user.getContrasenaHash());
        assertNotEquals(config.passwordEncoder().encode("a-valid-password"), user.getContrasenaHash());
    }

    @Test
    void rejectsUnknownUsersDisabledUsersAndWrongPasswords() {
        var details = config.userDetailsService(repository);
        assertThrows(UsernameNotFoundException.class, () -> details.loadUserByUsername("missing"));
        when(repository.findByUsuarioNormalizado("admin")).thenReturn(Optional.of(user(false, Role.cajero)));
        var manager = config.authenticationManager(config.authenticationProvider(details, config.passwordEncoder()));
        assertThrows(DisabledException.class, () -> manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated("admin", "a-valid-password")));
        when(repository.findByUsuarioNormalizado("admin")).thenReturn(Optional.of(user(true, Role.cajero)));
        assertThrows(BadCredentialsException.class, () -> manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated("admin", "wrong-password")));
    }
}
