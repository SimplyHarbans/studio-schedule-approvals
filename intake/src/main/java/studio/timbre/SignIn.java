package studio.timbre;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

@RestController
class SignIn {
    @GetMapping("/desk/")
    org.springframework.http.ResponseEntity<Void> desk() {
        return org.springframework.http.ResponseEntity.status(302).location(java.net.URI.create("/desk/index.html")).build();
    }

    @GetMapping(value = "/login", produces = MediaType.TEXT_HTML_VALUE)
    String login(CsrfToken csrf, HttpServletRequest request) {
        String notice = request.getParameter("error") != null ? "Sign-in failed. Check your details."
            : request.getParameter("logout") != null ? "Signed out. The draft has been cleared." : "";
        return """
            <!doctype html><html lang="en"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>Staff sign-in · Timbre</title><link rel="stylesheet" href="/screen.css"></head>
            <body><main class="signin">
            <p class="brand">Timbre <span>/ Staff intake</span></p>
            <h1>Open the inbox.</h1>
            <p>Turn an English or Norwegian rehearsal request into a booking brief for the studio desk.</p>
            <form method="post" action="/login">
            <input type="hidden" name="_csrf" value="%s">
            <label>Staff name<input name="username" autocomplete="username" value="coordinator" required></label>
            <label>Password<input type="password" name="password" autocomplete="current-password" required></label>
            <p role="status">%s</p><button>Sign in</button>
            </form><small>Local demonstration · Use fictional requests only</small>
            </main></body></html>
            """.formatted(HtmlUtils.htmlEscape(csrf.getToken()), notice);
    }
}
