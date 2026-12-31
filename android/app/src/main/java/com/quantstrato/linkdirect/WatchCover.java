package com.quantstrato.linkdirect;

import android.graphics.*;

final class WatchCover {
  private static final int WIDTH = 18, HEIGHT = 24;
  private static final String HEX = "0123456789abcdef";

  private WatchCover() {}

  static String encode(BookStore.Book book) {
    Bitmap image = book.cover == null ? null : ShelfCover.thumbnail(book.cover);
    if (image == null) return "";
    Bitmap tile = null;
    try {
      tile = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
      Canvas canvas = new Canvas(tile);
      canvas.drawColor(Color.WHITE);
      float scale = Math.min((float) WIDTH / image.getWidth(), (float) HEIGHT / image.getHeight());
      canvas.translate(
          (WIDTH - image.getWidth() * scale) / 2, (HEIGHT - image.getHeight() * scale) / 2);
      canvas.scale(scale, scale);
      canvas.drawBitmap(image, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));
      int[] pixels = new int[WIDTH * HEIGHT];
      tile.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
      StringBuilder result = new StringBuilder(pixels.length * 3);
      for (int color : pixels) {
        result.append(HEX.charAt(Color.red(color) >> 4));
        result.append(HEX.charAt(Color.green(color) >> 4));
        result.append(HEX.charAt(Color.blue(color) >> 4));
      }
      return result.toString();
    } catch (RuntimeException failed) {
      return "";
    } finally {
      if (tile != null) tile.recycle();
      image.recycle();
    }
  }
}
