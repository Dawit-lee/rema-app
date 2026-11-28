package app.rema.web;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.util.Map;
import org.springframework.web.util.HtmlUtils;

/** 주보에 넣을 교회별 QR 이미지(SVG). 글자는 보는 쪽 글꼴로 그려지고, 확대해도 깨지지 않는다 */
final class ChurchQr {

    static final String SITE = "https://rema.sarl";

    private ChurchQr() {}

    static String url(Church church) {
        return SITE + "/c/" + church.id;
    }

    static BitMatrix matrix(String text) {
        try {
            // 주보 인쇄가 번지거나 접혀도 읽히도록 오류 정정 M, 여백은 SVG에서 직접 둔다
            return new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0,
                    Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 0));
        } catch (WriterException e) {
            throw new IllegalStateException(e);
        }
    }

    static String svg(Church church) {
        BitMatrix qr = matrix(url(church));
        int n = qr.getWidth();
        StringBuilder path = new StringBuilder();
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (qr.get(x, y)) {
                    path.append('M').append(x).append(' ').append(y).append("h1v1h-1z");
                }
            }
        }
        // 600×800 카드, QR은 가운데 400칸. 색과 글꼴은 rema.css(--ink, --accent, --line, --serif)
        double scale = 400.0 / n;
        String name = HtmlUtils.htmlEscape(church.name == null ? "" : church.name);
        return """
                <svg xmlns="http://www.w3.org/2000/svg" width="600" height="800" viewBox="0 0 600 800">
                <rect width="600" height="800" fill="#ffffff"/>
                <rect x="12" y="12" width="576" height="776" rx="28" fill="none" stroke="#e4dccf" stroke-width="2"/>
                <text x="300" y="96" text-anchor="middle" font-family="Noto Serif KR, AppleMyungjo, serif" font-size="44" font-weight="700" fill="#7a3b2e">레마</text>
                <text x="300" y="160" text-anchor="middle" font-family="Noto Sans KR, Apple SD Gothic Neo, sans-serif" font-size="34" font-weight="700" fill="#2a2520">%s</text>
                <g transform="translate(100 210) scale(%s)"><path fill="#2a2520" shape-rendering="crispEdges" d="%s"/></g>
                <text x="300" y="690" text-anchor="middle" font-family="Noto Sans KR, Apple SD Gothic Neo, sans-serif" font-size="26" fill="#2a2520">QR을 찍으면 우리 교회 이번 주 말씀</text>
                <text x="300" y="736" text-anchor="middle" font-family="Noto Sans KR, Apple SD Gothic Neo, sans-serif" font-size="18" fill="#6b6157">rema.sarl</text>
                </svg>
                """.formatted(name, scale, path);
    }
}
