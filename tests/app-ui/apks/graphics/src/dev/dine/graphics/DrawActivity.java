// SPDX-License-Identifier: MIT
package dev.dine.graphics;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Picture;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;

/* A view drawn through Canvas, text, a Layout, paths, arcs, gradients, a layer and a nine-patch
 * included, for the app-ui suite: headless compares its display lists with draw.displaylist, gtk draws
 * it. It redraws after invalidate(), not after a layout at the same size (gtk does: :=bug-tracker::ATL-131=:), and after showing again
 * from INVISIBLE with an invalidate() while hidden; then it finishes. Beside it, a view scrolled by
 * 10 px keeps its selector background in place. */
public class DrawActivity extends Activity {
	static final String TAG = "graphics";
	private FrameLayout root;
	private View scrolled;

	private class DrawView extends View {
		private final Bitmap photo = BitmapFactory.decodeResource(getResources(), R.drawable.photo);
		private final Drawable frame = getResources().getDrawable(R.drawable.frame);
		private final BitmapDrawable filtered = new BitmapDrawable(getResources(), photo);
		private final Drawable icon = getResources().getDrawable(R.drawable.adaptive); // masked through a BitmapShader
		private final Picture picture = textPicture();
		private int draws;

		DrawView(Context context) {
			super(context);
		}

		@Override
		public void onDraw(Canvas canvas) {
			Paint fill = new Paint();
			fill.setColor(0xffff0000);
			canvas.drawRect(10, 10, 110, 60, fill);

			Paint stroke = new Paint();
			stroke.setColor(0xff0000ff);
			stroke.setStyle(Paint.Style.STROKE);
			stroke.setStrokeWidth(4);
			canvas.drawLine(0, 0, 100, 100, stroke);
			canvas.drawLines(new float[] {0, 120, 50, 120, 50, 130, 100, 130}, stroke);

			Matrix matrix = new Matrix();
			matrix.preScale(2, 2, 10, 10);
			matrix.preRotate(90, 50, 50);
			canvas.save();
			canvas.concat(matrix);
			canvas.drawRect(0, 0, 20, 10, fill);
			canvas.restore();

			Paint copy = new Paint(fill);
			fill.setColor(0xff00ff00);
			canvas.drawRect(120, 10, 170, 60, copy);

			Paint blue = new Paint();
			blue.setColor(0xff0000ff);
			canvas.save();
			canvas.clipRect(180, 10, 200, 30);
			canvas.drawRect(170, 0, 210, 40, blue);
			canvas.restore();
			canvas.save();
			canvas.clipRect(220, 10, 240, 30, Region.Op.DIFFERENCE);
			canvas.drawRect(210, 0, 250, 40, blue);
			canvas.restore();
			canvas.drawBitmap(photo, null, new Rect(260, 0, 324, 64), null);
			canvas.drawBitmap(photo, new Rect(0, 0, 0, 64), new Rect(260, 70, 324, 134), null); // a source with no area: not drawn

			// a copy keeps its paint's blend mode
			Paint clear = new Paint(fill);
			clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
			canvas.drawRect(0, 140, 10, 150, new Paint(clear));

			Paint text = new Paint();
			text.setTextSize(30);
			text.setTypeface(Typeface.DEFAULT_BOLD);
			canvas.drawText("Dine bold", 10, 190, text);
			Paint serif = new Paint(text);
			serif.setTypeface(Typeface.create(Typeface.SERIF, Typeface.ITALIC));
			canvas.drawText("serif italic", 10, 230, serif);
			Paint mono = new Paint(text);
			mono.setTypeface(Typeface.MONOSPACE);
			mono.setTextAlign(Paint.Align.CENTER);
			canvas.drawText("mono, centered", 160, 270, mono);
			Paint outline = new Paint(stroke);
			outline.setStrokeWidth(1);
			outline.setTextSize(30);
			canvas.drawText("outline", 10, 310, outline);
			StaticLayout layout = new StaticLayout("two lines from a Layout", new TextPaint(text), 300, Layout.Alignment.ALIGN_NORMAL, 1, 0, false);
			canvas.save();
			canvas.translate(330, 160);
			layout.draw(canvas);
			canvas.restore();

			Path shape = new Path();
			shape.moveTo(10, 330);
			shape.lineTo(60, 330);
			shape.quadTo(60, 380, 10, 380);
			shape.close();
			Path circle = new Path();
			circle.addCircle(35, 355, 20, Path.Direction.CW);
			canvas.save();
			canvas.clipPath(circle);
			canvas.drawPath(shape, fill);
			canvas.restore();
			canvas.drawArc(new RectF(70, 330, 120, 380), 0, 90, true, blue);
			canvas.drawArc(new RectF(130, 330, 180, 380), 0, 360, true, stroke); // the whole oval: no radius line
			canvas.drawArc(new RectF(190, 330, 240, 380), 180, 90, false, stroke);
			Paint gradient = new Paint();
			gradient.setShader(new LinearGradient(250, 330, 300, 330, 0xffff0000, 0xff0000ff, Shader.TileMode.MIRROR));
			canvas.drawRect(250, 330, 350, 380, gradient);
			Matrix shift = new Matrix();
			shift.setTranslate(10, 0);
			gradient.getShader().setLocalMatrix(shift); // after setShader: the next draw takes it
			canvas.drawRect(250, 385, 350, 395, gradient);
			Paint sweep = new Paint();
			sweep.setShader(new SweepGradient(505, 355, new int[] {0xffff0000, 0xff00ff00, 0xff0000ff}, null));
			canvas.drawCircle(505, 355, 25, sweep);
			GradientDrawable ring = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[] {0xffff0000, 0xff0000ff});
			ring.setGradientType(GradientDrawable.SWEEP_GRADIENT);
			ring.setBounds(540, 330, 590, 380);
			ring.draw(canvas);
			canvas.saveLayerAlpha(360, 330, 410, 380, 128);
			canvas.drawRect(360, 330, 410, 380, blue);
			canvas.drawCircle(385, 355, 10, copy);
			canvas.restore();
			frame.setBounds(420, 330, 460, 350); // stretched to 40x20; tinted below
			frame.draw(canvas);
			frame.setTint(0xff00ff00);
			frame.setBounds(470, 330, 473, 333); // smaller than its fixed parts: they shrink
			frame.draw(canvas);
			frame.setTintList(null);
			filtered.setColorFilter(0xff0000ff, PorterDuff.Mode.SRC_ATOP);
			filtered.setBounds(480, 330, 496, 346);
			filtered.draw(canvas);
			icon.setBounds(500, 330, 532, 362);
			icon.draw(canvas);
			ColorMatrix grey = new ColorMatrix();
			grey.setSaturation(0);
			Paint greyscale = new Paint();
			greyscale.setColorFilter(new ColorMatrixColorFilter(grey));
			canvas.drawBitmap(photo, null, new Rect(600, 330, 632, 362), greyscale);
			canvas.drawPicture(picture, new RectF(10, 400, 130, 430)); // replayed: its text stays text
			drawClipLevels(canvas, 140, 400);

			draws++;
			Log.i(TAG, "graphics draw layout lines " + layout.getLineCount());
			Log.i(TAG, "graphics draw " + draws);
			if (draws == 1) {
				post(new Runnable() {
					public void run() {
						invalidate();
					}
				});
			} else if (draws == 2) {
				post(new Runnable() {
					public void run() {
						afterLayout(new Runnable() {
							public void run() {
								hide();
							}
						});
					}
				});
			} else if (draws == 3) {
				post(new Runnable() {
					public void run() {
						resize();
					}
				});
			}
		}

		// the 40x40 background view gets a wider frame and nothing invalidates it: the draw pass
		// finds the new size
		private void resize() {
			scrolled.setLayoutParams(new FrameLayout.LayoutParams(60, 40, Gravity.BOTTOM));
			afterLayout(new Runnable() {
				public void run() {
					Log.i(TAG, "graphics draw resized");
					Log.i(TAG, "graphics draw done");
					finish();
				}
			});
		}

		private void hide() {
			Log.i(TAG, "graphics draw hidden");
			setVisibility(View.INVISIBLE);
			invalidate();
			afterLayout(new Runnable() {
				public void run() {
					Log.i(TAG, "graphics draw shown");
					setVisibility(View.VISIBLE);
				}
			});
		}

		// next after a layout pass at the same size, and after that pass's draws
		private void afterLayout(final Runnable next) {
			getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
				public void onGlobalLayout() {
					getViewTreeObserver().removeOnGlobalLayoutListener(this);
					post(next);
				}
			});
			requestLayout();
		}
	}

	private static Picture textPicture() {
		Picture picture = new Picture();
		Paint text = new Paint();
		text.setTextSize(20);
		picture.beginRecording(60, 15).drawText("picture", 0, 14, text);
		picture.endRecording();
		return picture;
	}

	private static Paint paint(int color) {
		Paint paint = new Paint();
		paint.setColor(color);
		return paint;
	}

	/* Levels of clips, 48x16 at x, y: two clips in one level with a clipped level inside, then a clip in
	 * a layer. Each restore ends its own level's clips and no more. */
	private static void drawClipLevels(Canvas canvas, int x, int y) {
		Paint red = paint(0xffff0000), green = paint(0xff00ff00), blue = paint(0xff0000ff);
		canvas.save();
		canvas.clipRect(x, y, x + 16, y + 16);
		canvas.clipRect(x, y, x + 32, y + 8);
		canvas.save();
		canvas.clipRect(x, y, x + 8, y + 16);
		canvas.drawRect(x, y, x + 48, y + 16, red);
		canvas.restore();
		canvas.drawRect(x + 8, y, x + 48, y + 16, green);
		canvas.restore();
		canvas.saveLayerAlpha(x + 24, y, x + 48, y + 16, 255);
		canvas.clipRect(x + 24, y, x + 32, y + 16);
		canvas.drawRect(x, y, x + 48, y + 16, blue);
		canvas.restore();
		canvas.drawRect(x + 40, y, x + 48, y + 16, red);
	}
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		root = new FrameLayout(this);
		root.addView(new DrawView(this));
		scrolled = new View(this);
		scrolled.setBackgroundResource(R.drawable.shared_selector);
		scrolled.scrollTo(0, 10);
		root.addView(scrolled, new FrameLayout.LayoutParams(40, 40, Gravity.BOTTOM));
		ImageView tinted = new ImageView(this);
		tinted.setImageResource(R.drawable.photo);
		tinted.setImageTintList(ColorStateList.valueOf(0xffff0000));
		root.addView(tinted, new FrameLayout.LayoutParams(16, 16, Gravity.BOTTOM | Gravity.RIGHT));
		setContentView(root);
	}
}
