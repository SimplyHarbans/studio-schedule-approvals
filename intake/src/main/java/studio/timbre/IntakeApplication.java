package studio.timbre;

import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@SpringBootApplication
public class IntakeApplication {
    public static void main(String[] args) {
        SpringApplication.run(IntakeApplication.class, args);
    }

    @Bean
    InMemoryUserDetailsManager staff(@Value("${TIMBRE_PASSWORD:}") String password,
                                    @Value("${TIMBRE_SECOND_PASSWORD:}") String secondPassword) {
        validatePassword(password, "TIMBRE_PASSWORD");
        var encoder = new BCryptPasswordEncoder();
        var users = new InMemoryUserDetailsManager(User.withUsername("coordinator")
            .password("{bcrypt}" + encoder.encode(password)).roles("COORDINATOR").build());
        if (!secondPassword.isBlank()) {
            validatePassword(secondPassword, "TIMBRE_SECOND_PASSWORD");
            users.createUser(User.withUsername("coordinator-two")
                .password("{bcrypt}" + encoder.encode(secondPassword)).roles("COORDINATOR").build());
        }
        return users;
    }

    private static void validatePassword(String password, String setting) {
        if (password.isBlank() || password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Set " + setting + " to at least 12 characters and at most 72 UTF-8 bytes.");
        }
    }

    @Bean
    @Order(1)
    SecurityFilterChain comparisonFrames(HttpSecurity http) throws Exception {
        // Only these read-only microfrontend documents may be framed, and only on this origin.
        return http.securityMatcher("/comparison/booking/**", "/comparison/invoice/**")
            .authorizeHttpRequests(a -> a.anyRequest().hasRole("COORDINATOR"))
            .exceptionHandling(e -> e.authenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/login")))
            .headers(h -> h.frameOptions(f -> f.sameOrigin())
                .contentSecurityPolicy(c -> c.policyDirectives(
                    "default-src 'self'; img-src 'self' data:; object-src 'none'; frame-ancestors 'self'; base-uri 'none'; form-action 'self'")))
            .build();
    }

    @Bean
    SecurityFilterChain staffPages(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(a -> a.requestMatchers("/screen.css", "/readyz", "/login").permitAll()
                .anyRequest().hasRole("COORDINATOR"))
            .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(
                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                PathPatternRequestMatcher.withDefaults().matcher("/api/**"))
                .defaultAuthenticationEntryPointFor(new LoginUrlAuthenticationEntryPoint("/login"), AnyRequestMatcher.INSTANCE))
            .formLogin(f -> f.loginPage("/login").defaultSuccessUrl("/", true).permitAll())
            .logout(l -> l.logoutSuccessUrl("/login?logout"))
            .headers(h -> h.contentSecurityPolicy(c -> c.policyDirectives(
                "default-src 'self'; img-src 'self' data:; object-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'")))
            .build();
    }
}

