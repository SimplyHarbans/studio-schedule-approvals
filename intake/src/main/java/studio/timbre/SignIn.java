package studio.timbre;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

@RestController
class SignIn {
    @GetMapping(value = "/readyz", produces = MediaType.TEXT_PLAIN_VALUE)
    String ready() { return "ready"; }

    @GetMapping("/desk/")
    org.springframework.http.ResponseEntity<Void> desk() {
        return org.springframework.http.ResponseEntity.status(302).location(java.net.URI.create("/desk/index.html")).build();
    }

    @GetMapping(value = "/login", produces = MediaType.TEXT_HTML_VALUE)
    String login(CsrfToken csrf, HttpServletRequest request) {
        String notice = request.getParameter("error") != null ? "Sign-in failed. Check your details."
            : request.getParameter("logout") != null ? "Signed out. Your saved cases remain available after your next sign-in." : "";
        return """
            <!doctype html><html lang="en"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>Staff sign-in · Timbre</title><link rel="stylesheet" href="/screen.css"></head>
            <body><main class="signin">
            <p class="brand">Timbre <span>/ Studio workspace</span></p>
            <h1>Open your studio.</h1>
            <p>Review a draft, inspect the AI decisions and follow a booking through to its invoice.</p>
            <form method="post" action="/login">
            <input type="hidden" name="_csrf" value="%s">
            <label>Staff name<input name="username" autocomplete="username" value="coordinator" required></label>
            <label>Password<input type="password" name="password" autocomplete="current-password" required></label>
            <p role="status">%s</p><button>Sign in</button>
            </form><small>Private rehearsal desk · Use fictional requests only</small>
            </main></body></html>
            """.formatted(HtmlUtils.htmlEscape(csrf.getToken()), notice);
    }
}

