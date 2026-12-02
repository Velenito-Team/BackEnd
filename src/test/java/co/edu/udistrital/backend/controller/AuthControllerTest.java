package co.edu.udistrital.backend.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import co.edu.udistrital.backend.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;

class AuthControllerTest {
    final AuthenticationManager manager = mock(AuthenticationManager.class);
    final SecurityContextRepository contexts = mock(SecurityContextRepository.class);
    final UserService users = mock(UserService.class);
    final AuthController controller = new AuthController(manager, contexts, users);

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void rejectsMissingCredentialsBeforeAuthentication() {
        assertThrows(BadCredentialsException.class, () -> controller.login(null, null, null));
        assertThrows(BadCredentialsException.class, () -> controller.login(new AuthController.LoginRequest(null, "p"), null, null));
        assertThrows(BadCredentialsException.class, () -> controller.login(new AuthController.LoginRequest("u", null), null, null));
        verifyNoInteractions(manager, contexts, users);
    }

    @Test void rotatesSessionAndPersistsOnlyAuthenticatedContext() {
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        String previousId = request.getSession().getId();
        var authenticated = UsernamePasswordAuthenticationToken.authenticated("admin", null, java.util.List.of());
        when(manager.authenticate(any())).thenReturn(authenticated);
        controller.login(new AuthController.LoginRequest("admin", "password"), request, response);
        assertNotEquals(previousId, request.getSession().getId());
        assertSame(authenticated, SecurityContextHolder.getContext().getAuthentication());
        verify(contexts).saveContext(same(SecurityContextHolder.getContext()), same(request), same(response));
        verify(users).findByUsername("admin");
    }

    @Test void badPasswordDoesNotCreateSessionOrSaveContext() {
        var request = new MockHttpServletRequest();
        when(manager.authenticate(any())).thenThrow(new BadCredentialsException("invalid"));
        assertThrows(BadCredentialsException.class, () -> controller.login(new AuthController.LoginRequest("admin", "bad"), request, new MockHttpServletResponse()));
        assertNull(request.getSession(false));
        verifyNoInteractions(contexts, users);
    }

    @Test void logoutInvalidatesSessionAndAlsoWorksWithoutOne() {
        var request = new MockHttpServletRequest();
        var session = (org.springframework.mock.web.MockHttpSession) request.getSession();
        assertEquals(204, controller.logout(request).getStatusCode().value());
        assertTrue(session.isInvalid());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        assertEquals(204, controller.logout(new MockHttpServletRequest()).getStatusCode().value());
    }
}
