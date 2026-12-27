package uk.co.rebuttalchat.rebuttal.glide;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.util.TypedValue;

import androidx.annotation.NonNull;

import com.bumptech.glide.load.Options;
import com.bumptech.glide.load.ResourceDecoder;
import com.bumptech.glide.load.engine.Resource;
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool;
import com.bumptech.glide.load.resource.bitmap.BitmapResource;
import com.bumptech.glide.request.target.Target;
import com.caverock.androidsvg.PreserveAspectRatio;
import com.caverock.androidsvg.RenderOptions;
import com.caverock.androidsvg.SVG;
import com.caverock.androidsvg.SVGParseException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import uk.co.rebuttalchat.rebuttal.R;
import uk.co.rebuttalchat.rebuttal.settings.ClientPreferences;
import uk.co.rebuttalchat.rebuttal.settings.ThemeFamily;

public final class SvgBitmapDecoder implements ResourceDecoder<InputStream, Bitmap> {
    private static final int HEADER_PEEK_BYTES = 512;
    private static final int DEFAULT_FALLBACK_SIZE_PX = 256;

    private final Context appContext;
    private final BitmapPool bitmapPool;

    public SvgBitmapDecoder(@NonNull Context appContext, @NonNull BitmapPool bitmapPool) {
        this.appContext = appContext.getApplicationContext();
        this.bitmapPool = bitmapPool;
    }

    @Override
    public boolean handles(@NonNull InputStream source, @NonNull Options options) throws IOException {
        source.mark(HEADER_PEEK_BYTES);
        byte[] buf = new byte[HEADER_PEEK_BYTES];
        int read = source.read(buf);
        source.reset();
        if (read <= 0) {
            return false;
        }
        String head = new String(buf, 0, read, StandardCharsets.UTF_8).trim().toLowerCase(Locale.ROOT);
        return head.startsWith("<svg") || (head.startsWith("<?xml") && head.contains("<svg"));
    }

    @Override
    public Resource<Bitmap> decode(@NonNull InputStream source, int width, int height, @NonNull Options options)
            throws IOException {
        try {
            SVG svg = SVG.getFromInputStream(source);

            float docW = svg.getDocumentWidth();
            float docH = svg.getDocumentHeight();
            RectF viewBox = svg.getDocumentViewBox();

            if (viewBox == null && docW > 0 && docH > 0) {
                svg.setDocumentViewBox(0f, 0f, docW, docH);
                viewBox = svg.getDocumentViewBox();
            }

            float intrinsicW = (viewBox != null && viewBox.width() > 0)
                    ? viewBox.width()
                    : (docW > 0 ? docW : DEFAULT_FALLBACK_SIZE_PX);
            float intrinsicH = (viewBox != null && viewBox.height() > 0)
                    ? viewBox.height()
                    : (docH > 0 ? docH : DEFAULT_FALLBACK_SIZE_PX);
            float aspect = intrinsicW / intrinsicH;

            int maxW = (width > 0) ? width : DEFAULT_FALLBACK_SIZE_PX;
            int maxH = (height > 0) ? height : DEFAULT_FALLBACK_SIZE_PX;

            int targetW;
            int targetH;
            if (maxW / (float) maxH > aspect) {
                targetH = maxH;
                targetW = Math.max(1, Math.round(maxH * aspect));
            } else {
                targetW = maxW;
                targetH = Math.max(1, Math.round(maxW / aspect));
            }

            svg.setDocumentWidth(targetW);
            svg.setDocumentHeight(targetH);
            svg.setDocumentPreserveAspectRatio(PreserveAspectRatio.LETTERBOX);

            int iconColor = resolveThemeIconColor();
            String rgba = String.format(
                    Locale.US,
                    "rgba(%d, %d, %d, %.3f)",
                    Color.red(iconColor),
                    Color.green(iconColor),
                    Color.blue(iconColor),
                    Color.alpha(iconColor) / 255f
            );
            RenderOptions renderOpts = new RenderOptions().css("svg { color: " + rgba + "; }");

            Bitmap bitmap = bitmapPool.get(targetW, targetH, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.TRANSPARENT);
            Canvas canvas = new Canvas(bitmap);
            svg.renderToCanvas(canvas, renderOpts);
            return BitmapResource.obtain(bitmap, bitmapPool);
        } catch (SVGParseException ex) {
            throw new IOException("Cannot load SVG", ex);
        }
    }

    private int resolveThemeIconColor() {
        ClientPreferences pref = new ClientPreferences(appContext);
        boolean isLight = pref.isLightTheme();
        ThemeFamily family = pref.getThemeFamily();
        int styleRes = isLight ? family.lightStyleRes : family.darkStyleRes;
        Resources.Theme theme = appContext.getResources().newTheme();
        theme.applyStyle(styleRes, true);
        TypedValue tv = new TypedValue();
        if (theme.resolveAttribute(R.attr.iconCurrentColor, tv, true)) {
            return tv.data;
        }
        return isLight ? Color.BLACK : Color.WHITE;
    }
}
