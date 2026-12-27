package uk.co.rebuttalchat.rebuttal.glide;

import android.graphics.Bitmap;

import androidx.annotation.NonNull;

import com.bumptech.glide.load.Options;
import com.bumptech.glide.load.ResourceDecoder;
import com.bumptech.glide.load.engine.Resource;
import com.bumptech.glide.util.ByteBufferUtil;

import java.io.IOException;
import java.nio.ByteBuffer;

public final class SvgByteBufferBitmapDecoder implements ResourceDecoder<ByteBuffer, Bitmap> {
    private final SvgBitmapDecoder streamDecoder;

    public SvgByteBufferBitmapDecoder(@NonNull SvgBitmapDecoder streamDecoder) {
        this.streamDecoder = streamDecoder;
    }

    @Override
    public boolean handles(@NonNull ByteBuffer source, @NonNull Options options) throws IOException {
        return streamDecoder.handles(ByteBufferUtil.toStream(source.asReadOnlyBuffer()), options);
    }

    @Override
    public Resource<Bitmap> decode(@NonNull ByteBuffer source, int width, int height, @NonNull Options options)
            throws IOException {
        return streamDecoder.decode(ByteBufferUtil.toStream(source.asReadOnlyBuffer()), width, height, options);
    }
}
