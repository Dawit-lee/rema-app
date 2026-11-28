package app.rema.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class ChurchQrTest {

    static Church church(Church.Status status) {
        Church c = new Church();
        c.id = "UCaaaaaaaaaaaaaaaaaaaaaa";
        c.name = "하늘빛 <감리>교회";
        c.status = status;
        return c;
    }

    ChurchController controller(Church c) {
        ChurchService service = mock(ChurchService.class);
        when(service.find(c.id)).thenReturn(Optional.of(c));
        when(service.find("none")).thenReturn(Optional.empty());
        return new ChurchController(service);
    }

    @Test
    void approvedChurchGetsQrPointingToItsPage() throws Exception {
        Church c = church(Church.Status.APPROVED);
        String svg = controller(c).qr(c.id);

        assertTrue(svg.startsWith("<svg"));
        assertTrue(svg.contains("하늘빛 &lt;감리&gt;교회"), "교회 이름은 이스케이프해 넣는다");
        assertTrue(svg.contains("QR을 찍으면 우리 교회 이번 주 말씀"));
        assertEquals("https://rema.sarl/c/UCaaaaaaaaaaaaaaaaaaaaaa", decode(ChurchQr.matrix(ChurchQr.url(c))));
    }

    @Test
    void otherChurchesGet404() {
        for (Church.Status s : new Church.Status[] {Church.Status.REQUESTED, Church.Status.HELD,
                Church.Status.REJECTED, Church.Status.STOPPED}) {
            Church c = church(s);
            assertThrows(ResponseStatusException.class, () -> controller(c).qr(c.id), s.name());
        }
        Church c = church(Church.Status.APPROVED);
        assertThrows(ResponseStatusException.class, () -> controller(c).qr("none"));
    }

    /** 칸 하나를 4픽셀, 여백 4칸으로 그려 실제 스캐너처럼 읽어 본다 */
    static String decode(BitMatrix m) throws Exception {
        int cell = 4, quiet = 4, n = m.getWidth(), size = (n + quiet * 2) * cell;
        int[] px = new int[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int mx = x / cell - quiet, my = y / cell - quiet;
                boolean dark = mx >= 0 && my >= 0 && mx < n && my < n && m.get(mx, my);
                px[y * size + x] = dark ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(
                new RGBLuminanceSource(size, size, px)))).getText();
    }
}
