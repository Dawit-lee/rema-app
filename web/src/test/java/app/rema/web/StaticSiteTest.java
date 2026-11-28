package app.rema.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class StaticSiteTest {

    @Test
    void hidesAdminAndFindsLocalAssets() {
        String html = """
                <html><head><link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=x">
                <link rel="stylesheet" href="/rema-0a1b2c.css"></head>
                <body><img src="/illustration-9f.svg"><a href="/app/rema.apk">apk</a><a href="/app">앱</a></body></html>""";
        assertTrue(StaticSite.forStaticSite(html).contains(StaticSite.HIDE_ADMIN + "</head>"));
        assertEquals(Set.of("/rema-0a1b2c.css", "/illustration-9f.svg"), StaticSite.localAssets(html));
    }
}
