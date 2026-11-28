package app.rema.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 비용이 드는 동작(말씀 등록, 교회 승인, 카드 다시 만들기, 정적 사이트 배포)만 관리자 비밀번호(HTTP Basic)로 막는다.
 * 이번 주 말씀·앱 API·APK는 교인 누구나 로그인 없이 본다.
 */
@Component
public class AdminAuthFilter extends OncePerRequestFilter {

    private final byte[] password;

    public AdminAuthFilter(@Value("${rema.admin-password:}") String password) {
        this.password = password.getBytes(StandardCharsets.UTF_8);
    }

    static boolean isAdminRequest(String method, String path) {
        return path.equals("/new")
                || path.equals("/channel") || path.startsWith("/channel/")
                || path.startsWith("/site/")
                || path.startsWith("/admin/")
                || ("POST".equals(method) && path.startsWith("/sermons"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!isAdminRequest(request.getMethod(), request.getRequestURI()) || authorized(request)) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setHeader("WWW-Authenticate", "Basic realm=\"rema\", charset=\"UTF-8\"");
        response.setContentType("text/html; charset=UTF-8");
        response.getWriter().write("<p style=\"font-family:sans-serif;padding:24px\">관리자만 쓸 수 있는 화면이에요. "
                + "<a href=\"/\">이번 주 말씀으로 돌아가기</a></p>");
    }

    private boolean authorized(HttpServletRequest request) {
        if (password.length == 0) {
            // 비밀번호를 정하지 않았으면 이 Mac에서 직접 연 경우만 허용 (터널로 들어온 요청은 Cf-Connecting-Ip가 붙는다)
            String ip = request.getRemoteAddr();
            boolean local = "127.0.0.1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip) || "::1".equals(ip);
            return local && request.getHeader("Cf-Connecting-Ip") == null;
        }
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Basic ")) {
            return false;
        }
        String decoded;
        try {
            decoded = new String(Base64.getDecoder().decode(header.substring(6).trim()), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return false;
        }
        int colon = decoded.indexOf(':');
        byte[] given = decoded.substring(colon + 1).getBytes(StandardCharsets.UTF_8); // 아이디는 아무거나
        return colon >= 0 && MessageDigest.isEqual(given, password);
    }
}
