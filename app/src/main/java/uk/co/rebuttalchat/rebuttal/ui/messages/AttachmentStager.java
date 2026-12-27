package uk.co.rebuttalchat.rebuttal.ui.messages;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.OpenableColumns;

import androidx.annotation.NonNull;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLConnection;

public final class AttachmentStager {
    private static final int MAX_COMPRESSED_DIMENSION_PX = 1920;
    private static final int JPEG_QUALITY = 85;
    private static final int IO_BUFFER_SIZE = 8192;

    public record StagedAttachment(@NonNull String mimeType, @NonNull File stagedFile) {}

    private AttachmentStager() {}

    @NonNull
    public static String resolveFileName(@NonNull Context ctx, @NonNull Uri uri) {
        String name = null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor c = ctx.getContentResolver()
                    .query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    name = c.getString(0);
                }
            } catch (Exception ignored) {}
        }
        if (name == null) {
            String path = uri.getLastPathSegment();
            name = (path != null && !path.isEmpty()) ? path : "image.jpg";
        }
        return name;
    }

    @NonNull
    public static StagedAttachment stageToFile(
            @NonNull Context appCtx,
            @NonNull Uri uri,
            @NonNull File targetFile,
            boolean compressImages
    ) throws IOException {
        File parent = targetFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        String contentMime = appCtx.getContentResolver().getType(uri);
        String detectedMime = null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        if (contentMime == null || contentMime.startsWith("image/")) {
            bounds.inJustDecodeBounds = true;
            try (InputStream is = appCtx.getContentResolver().openInputStream(uri)) {
                if (is != null) {
                    BitmapFactory.decodeStream(is, null, bounds);
                }
            }
            detectedMime = bounds.outMimeType;
        }
        boolean isAnimatedFormat = "image/gif".equalsIgnoreCase(detectedMime)
                || "image/webp".equalsIgnoreCase(detectedMime);

        if (compressImages && !isAnimatedFormat && bounds.outWidth > 0 && bounds.outHeight > 0) {
            int sampleSize = 1;
            while ((bounds.outWidth / sampleSize) > MAX_COMPRESSED_DIMENSION_PX
                    || (bounds.outHeight / sampleSize) > MAX_COMPRESSED_DIMENSION_PX) {
                sampleSize *= 2;
            }
            BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
            decodeOpts.inSampleSize = sampleSize;
            try (InputStream is = appCtx.getContentResolver().openInputStream(uri)) {
                Bitmap bmp = is != null ? BitmapFactory.decodeStream(is, null, decodeOpts) : null;
                if (bmp != null) {
                    try (FileOutputStream out = new FileOutputStream(targetFile)) {
                        bmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out);
                    } finally {
                        bmp.recycle();
                    }
                    return new StagedAttachment("image/jpeg", targetFile);
                }
            }
        }

        try (InputStream rawIn = appCtx.getContentResolver().openInputStream(uri)) {
            if (rawIn == null) {
                throw new IOException("Unable to read attachment");
            }
            BufferedInputStream bis = new BufferedInputStream(rawIn);
            String streamMime = URLConnection.guessContentTypeFromStream(bis);
            String resolvedMime = (detectedMime != null && !detectedMime.isEmpty())
                    ? detectedMime
                    : (streamMime != null && !streamMime.isEmpty()
                    ? streamMime
                    : appCtx.getContentResolver().getType(uri));
            if (resolvedMime == null || resolvedMime.isEmpty()) {
                resolvedMime = "application/octet-stream";
            }

            try (FileOutputStream out = new FileOutputStream(targetFile)) {
                byte[] chunk = new byte[IO_BUFFER_SIZE];
                int n;
                while ((n = bis.read(chunk)) != -1) {
                    out.write(chunk, 0, n);
                }
            }
            return new StagedAttachment(resolvedMime, targetFile);
        }
    }
}