package app.rema.android;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.util.TypedValue;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RemoteViews;
import android.widget.TextView;
import android.widget.Toast;
import java.io.FileOutputStream;
import java.io.IOException;

/** 오늘의 말씀 카드를 위젯과 같은 모습의 이미지로 만들어 카톡 등으로 공유한다. */
final class CardShare {

    private static final int WIDTH_PX = 1080;
    private static final String INSTALL_URL = "https://rema.sarl/app";

    private CardShare() {}

    static void share(Activity activity) {
        WordStore.Today today = new WordStore(activity).today();
        if (today == null) {
            Toast.makeText(activity, "아직 받은 말씀이 없어요", Toast.LENGTH_SHORT).show();
            return;
        }
        try (FileOutputStream out = new FileOutputStream(CardImageProvider.file(activity))) {
            render(activity).compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (IOException e) {
            Toast.makeText(activity, "카드 이미지를 만들지 못했어요", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, CardImageProvider.CARD)
                .putExtra(Intent.EXTRA_TEXT, today.bubble() + "\n\n" + today.keySentence()
                        + "\n\n레마 · 이번 주 말씀 위젯 " + INSTALL_URL)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("", CardImageProvider.CARD));
        activity.startActivity(Intent.createChooser(send, "말씀 카드 보내기"));
    }

    /** 위젯 큰 화면(아멘 버튼 제외)을 배경 위에 얹고 아래에 레마 표시를 붙인다. */
    private static Bitmap render(Activity activity) {
        float dp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1, activity.getResources().getDisplayMetrics());
        int pad = Math.round(24 * dp);

        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(activity.getColor(R.color.widget_wall));
        page.setPadding(pad, pad, pad, Math.round(16 * dp));

        RemoteViews widget = RemaWidget.build(activity, R.layout.widget_rema);
        widget.setViewVisibility(R.id.amen, View.GONE);
        FrameLayout holder = new FrameLayout(activity);
        holder.addView(widget.apply(activity, holder));
        page.addView(holder, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.round(320 * dp)));

        TextView mark = new TextView(activity);
        mark.setText("레마 · 이번 주 말씀");
        mark.setTextColor(0xFFFFFFFF);
        mark.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        markParams.topMargin = Math.round(12 * dp);
        markParams.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        page.addView(mark, markParams);

        page.measure(View.MeasureSpec.makeMeasureSpec(WIDTH_PX, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        page.layout(0, 0, page.getMeasuredWidth(), page.getMeasuredHeight());
        Bitmap bitmap = Bitmap.createBitmap(page.getMeasuredWidth(), page.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
        page.draw(new Canvas(bitmap));
        return bitmap;
    }
}
