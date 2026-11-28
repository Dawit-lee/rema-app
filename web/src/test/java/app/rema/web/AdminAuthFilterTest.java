package app.rema.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class AdminAuthFilterTest {

    private static int status(AdminAuthFilter filter, MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    private static MockHttpServletRequest post(String path, String password) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("Cf-Connecting-Ip", "1.2.3.4"); // 터널을 거쳐 들어온 요청
        if (password != null) {
            request.addHeader("Authorization", "Basic " + Base64.getEncoder()
                    .encodeToString(("admin:" + password).getBytes(StandardCharsets.UTF_8)));
        }
        return request;
    }

    @Test
    void onlyCostlyActionsAreAdmin() {
        assertTrue(AdminAuthFilter.isAdminRequest("POST", "/sermons"));
        assertTrue(AdminAuthFilter.isAdminRequest("POST", "/sermons/abc/regenerate"));
        assertTrue(AdminAuthFilter.isAdminRequest("GET", "/channel"));
        assertTrue(AdminAuthFilter.isAdminRequest("POST", "/admin/churches/UC1"));
        assertFalse(AdminAuthFilter.isAdminRequest("POST", "/api/churches"));
        assertFalse(AdminAuthFilter.isAdminRequest("GET", "/start"));
        assertTrue(AdminAuthFilter.isAdminRequest("GET", "/new"));
        assertTrue(AdminAuthFilter.isAdminRequest("POST", "/site/publish"));
        assertFalse(AdminAuthFilter.isAdminRequest("GET", "/"));
        assertFalse(AdminAuthFilter.isAdminRequest("GET", "/sermons/abc"));
        assertFalse(AdminAuthFilter.isAdminRequest("GET", "/api/current"));
        assertFalse(AdminAuthFilter.isAdminRequest("GET", "/app/rema.apk"));
        assertFalse(AdminAuthFilter.isAdminRequest("GET", "/channelx"));
    }

    @Test
    void checksPasswordThroughTunnel() throws Exception {
        AdminAuthFilter filter = new AdminAuthFilter("비밀");
        assertEquals(401, status(filter, post("/sermons", null)));
        assertEquals(401, status(filter, post("/sermons", "틀림")));
        assertEquals(200, status(filter, post("/sermons", "비밀")));
        assertEquals(200, status(filter, new MockHttpServletRequest("GET", "/api/current")));
    }

    @Test
    void withoutPasswordOnlyThisMacCanAdmin() throws Exception {
        AdminAuthFilter filter = new AdminAuthFilter("");
        assertEquals(401, status(filter, post("/channel/check", "아무거나")));
        MockHttpServletRequest local = new MockHttpServletRequest("POST", "/channel/check");
        local.setRemoteAddr("127.0.0.1");
        assertEquals(200, status(filter, local));
    }
}
