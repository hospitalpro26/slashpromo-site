package com.slashpromo.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.util.Base64;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/** Bounded, device-local image import. The entire reviewed image is retained; no ink is invented. */
final class MlcSignatureImage {
    static final int MAX_INPUT_BYTES = 12 * 1024 * 1024;
    static final int MAX_PNG_BYTES = 256 * 1024;
    static final int MAX_WIDTH = 2048, MAX_HEIGHT = 1024;
    private static final int MAX_INPUT_DIMENSION = 32768;
    private static final long MAX_INPUT_PIXELS = 80_000_000L;

    static final class Result {
        final Bitmap bitmap;
        final String dataUrl;
        final int pngBytes;
        Result(Bitmap bitmap, String dataUrl, int pngBytes) {
            this.bitmap = bitmap; this.dataUrl = dataUrl; this.pngBytes = pngBytes;
        }
    }

    private MlcSignatureImage() {}

    /** Caller closes the input and owns/recycles the returned preview bitmap. */
    static Result read(InputStream input) throws IOException {
        if (input == null) throw new IllegalArgumentException("The selected image could not be opened. Choose it again.");
        byte[] source = null;
        Bitmap bitmap = null;
        try {
            source = readBounded(input);
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(source, 0, source.length, bounds);
            if (!("image/png".equals(bounds.outMimeType) || "image/jpeg".equals(bounds.outMimeType)
                    || "image/webp".equals(bounds.outMimeType)) || bounds.outWidth < 1 || bounds.outHeight < 1)
                throw new IllegalArgumentException("Choose a readable PNG, JPG or WebP signature image.");
            if (bounds.outWidth > MAX_INPUT_DIMENSION || bounds.outHeight > MAX_INPUT_DIMENSION
                    || (long)bounds.outWidth * bounds.outHeight > MAX_INPUT_PIXELS)
                throw new IllegalArgumentException("This image has too many pixels. Choose an image of 80 megapixels or fewer.");

            int orientation = orientation(source);
            boolean swapsAxes = orientation >= ExifInterface.ORIENTATION_TRANSPOSE
                && orientation <= ExifInterface.ORIENTATION_ROTATE_270;
            int orientedWidth = swapsAxes ? bounds.outHeight : bounds.outWidth;
            int orientedHeight = swapsAxes ? bounds.outWidth : bounds.outHeight;
            BitmapFactory.Options decode = new BitmapFactory.Options();
            decode.inPreferredConfig = Bitmap.Config.ARGB_8888;
            decode.inSampleSize = 1;
            // Decode close to the final size, before allocating the image pixels.
            while (orientedWidth / decode.inSampleSize > MAX_WIDTH * 2
                    || orientedHeight / decode.inSampleSize > MAX_HEIGHT * 2)
                decode.inSampleSize *= 2;
            bitmap = BitmapFactory.decodeByteArray(source, 0, source.length, decode);
            if (bitmap == null) throw new IllegalArgumentException("The signature image could not be decoded. Choose another image.");
            bitmap = orient(bitmap, orientation);
            bitmap = fit(bitmap, MAX_WIDTH, MAX_HEIGHT);

            for (int attempt = 0; attempt < 12; attempt++) {
                byte[] png;
                try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                        throw new IOException("Cannot prepare the signature image.");
                    png = out.toByteArray();
                }
                try {
                    if (png.length <= MAX_PNG_BYTES) {
                        Result result = new Result(bitmap,
                            "data:image/png;base64," + Base64.encodeToString(png, Base64.NO_WRAP), png.length);
                        bitmap = null;
                        return result;
                    }
                    double scale = Math.max(0.5, Math.min(0.85, Math.sqrt((MAX_PNG_BYTES * 0.85) / png.length)));
                    int width = Math.max(1, (int)Math.floor(bitmap.getWidth() * scale));
                    int height = Math.max(1, (int)Math.floor(bitmap.getHeight() * scale));
                    if (width == bitmap.getWidth() && height == bitmap.getHeight()) break;
                    bitmap = replace(bitmap, Bitmap.createScaledBitmap(bitmap, width, height, true));
                } finally { Arrays.fill(png, (byte)0); }
            }
            throw new IllegalArgumentException("This image cannot fit the signature limit. Choose a smaller, clearer image.");
        } catch (OutOfMemoryError exhausted) {
            throw new IllegalArgumentException("This image needs too much memory. Choose a smaller signature image.");
        } finally {
            if (source != null) Arrays.fill(source, (byte)0);
            if (bitmap != null) bitmap.recycle();
        }
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            try {
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (out.size() + count > MAX_INPUT_BYTES)
                        throw new IllegalArgumentException("Choose a signature image no larger than 12 MB.");
                    out.write(buffer, 0, count);
                }
                return out.toByteArray();
            } finally { Arrays.fill(buffer, (byte)0); }
        }
    }

    private static int orientation(byte[] source) {
        try (ByteArrayInputStream input = new ByteArrayInputStream(source)) {
            return new ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException | RuntimeException ignored) {
            // Metadata can be absent or unsupported on an older Android version.
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    private static Bitmap orient(Bitmap source, int orientation) {
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: matrix.setScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_180: matrix.setRotate(180); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: matrix.setScale(1, -1); break;
            case ExifInterface.ORIENTATION_TRANSPOSE: matrix.setRotate(90); matrix.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_90: matrix.setRotate(90); break;
            case ExifInterface.ORIENTATION_TRANSVERSE: matrix.setRotate(270); matrix.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_270: matrix.setRotate(270); break;
            default: return source;
        }
        return replace(source, Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), matrix, true));
    }

    private static Bitmap fit(Bitmap source, int maxWidth, int maxHeight) {
        double scale = Math.min(1, Math.min((double)maxWidth / source.getWidth(), (double)maxHeight / source.getHeight()));
        if (scale == 1) return source;
        return replace(source, Bitmap.createScaledBitmap(source,
            Math.max(1, (int)Math.floor(source.getWidth() * scale)),
            Math.max(1, (int)Math.floor(source.getHeight() * scale)), true));
    }

    private static Bitmap replace(Bitmap before, Bitmap after) {
        if (before != after) before.recycle();
        return after;
    }
}
