package pl.bbaldyga.orderservice.support;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

/**
 * Fake authentication for MockMvc tests. jwt() bypasses real token validation, so the authorities
 * (what our JwtAuthenticationConverter would produce from realm_access.roles) are set explicitly.
 */
public final class TestAuth {

    private TestAuth() {
    }

    public static RequestPostProcessor user() {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    public static RequestPostProcessor admin() {
        return jwt().authorities(
                new SimpleGrantedAuthority("ROLE_ADMIN"),
                new SimpleGrantedAuthority("ROLE_USER"));
    }
}
