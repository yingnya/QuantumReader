package com.quantstrato.linkdirect;

import android.content.Context;
import android.graphics.*;
import android.view.ViewTreeObserver;
import android.widget.LinearLayout;
import java.io.File;
import java.util.concurrent.Executor;

/** Draw the original generated cover until a visible book has usable artwork. */
final class ShelfCover extends LinearLayout implements ViewTreeObserver.OnPreDrawListener {
  private final File file;
  private final Executor disk;
  private final float[] radii;
  private final Rect visible = new Rect();
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private final Path outline = new Path();
  private boolean loading;
  private boolean failed;
  private Bitmap artwork;

  ShelfCover(Context context, File file, Executor disk, float[] radii) {
    super(context);
    this.file = file;
    this.disk = disk;
    this.radii = radii;
    setOrientation(VERTICAL);
  }

  @Override protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    if (file != null) getViewTreeObserver().addOnPreDrawListener(this);
  }

  @Override protected void onDetachedFromWindow() {
    getViewTreeObserver().removeOnPreDrawListener(this);
    artwork = null;
    super.onDetachedFromWindow();
  }

  @Override public boolean onPreDraw() {
    if (failed || loading) return true;
    if (!isShown() || !getLocalVisibleRect(visible)) {
      if (artwork != null) {
        artwork = null;
        invalidate();
      }
    } else if (artwork == null) {
      loading = true;
      disk.execute(() -> {
        Bitmap result = thumbnail(file);
        post(() -> {
          loading = false;
          failed = result == null;
          if (isAttachedToWindow()) {
            artwork = result;
            invalidate();
          }
        });
      });
    }
    return true;
  }

  static Bitmap thumbnail(File file) {
    try {
      BitmapFactory.Options options = new BitmapFactory.Options();
      options.inJustDecodeBounds = true;
      BitmapFactory.decodeFile(file.getPath(), options);
      int width = options.outWidth, height = options.outHeight;
      if (width <= 0 || height <= 0 || width > 32768 || height > 32768) return null;
      options.inSampleSize = 1;
      while (Math.max(width, height) / options.inSampleSize > 512) options.inSampleSize *= 2;
      options.inJustDecodeBounds = false;
      return BitmapFactory.decodeFile(file.getPath(), options);
    } catch (RuntimeException badImage) {
      return null;
    }
  }

  @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
    super.onSizeChanged(w, h, oldw, oldh);
    outline.reset();
    outline.addRoundRect(0, 0, w, h, radii, Path.Direction.CW);
  }

  @Override protected void dispatchDraw(Canvas canvas) {
    if (artwork == null) {
      super.dispatchDraw(canvas);
      return;
    }
    float width = getWidth(), height = getHeight();
    float scale = Math.max(width / artwork.getWidth(), height / artwork.getHeight());
    int save = canvas.save();
    canvas.clipPath(outline);
    canvas.drawColor(Color.WHITE);
    canvas.translate((width - artwork.getWidth() * scale) / 2, (height - artwork.getHeight() * scale) / 2);
    canvas.scale(scale, scale);
    canvas.drawBitmap(artwork, 0, 0, paint);
    canvas.restoreToCount(save);
  }
}
