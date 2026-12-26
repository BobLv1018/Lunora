package lab;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Picture;
import com.qyin.liquidglass.GlassLens;
import com.qyin.liquidglass.GlassMotion;
import com.qyin.liquidglass.GlassStrip;
import com.qyin.liquidglass.GlassStyle;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

/** Exercise the real Android drawing code independently of music or account state. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 35}, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GlassV3RenderTest {
    @Test public void stackedLensFitsSixTabsAtBothEnds() throws Exception {
        GlassStyle style = new GlassStyle();
        GlassLens base = new GlassLens();
        GlassStrip strip = new GlassStrip(new GlassMotion(GlassMotion.TABS),base);
        java.lang.reflect.Field bounds = GlassStrip.class.getDeclaredField("area");
        bounds.setAccessible(true);
        try {
            for (int slot : new int[]{0,5}) {
                strip.resize(0);
                strip.resize(6);
                strip.stacked(true);
                for (int i=0;i<6;i++) strip.slot(i,i*60,60,true,false);
                strip.sync(slot);
                for (int height : new int[]{50,60}) {
                    Bitmap bitmap = Bitmap.createBitmap(360,height,Bitmap.Config.ARGB_8888);
                    strip.draw(new Canvas(bitmap),360,height,1,style,local -> local.drawColor(Color.BLUE));
                    android.graphics.RectF lens = (android.graphics.RectF)bounds.get(strip);
                    assertTrue(lens.toString(),lens.contains(slot*60+16,3,slot*60+44,height-3));
                    assertTrue(lens.left>=0 && lens.right<=360 && lens.top>=0 && lens.bottom<=height);
                }
            }
        } finally { strip.release();base.release(); }
    }

    @Test @Config(sdk = 35)
    public void recordingSupportsMobileOpticsAndStudioLens() {
        android.graphics.RuntimeShader shader = new android.graphics.RuntimeShader(
            com.lladlam.melox.ui.glass.LiquidOpticsKt.LiquidOpticsShader);
        shader.setFloatUniform("sun", 0, -1);
        shader.setFloatUniform("lighting", 1.2f, .38f, 4f, 1.04f);
        shader.setFloatUniform("geometry", 2, 0);
        shader.setFloatUniform("touch", .5f, 1);
        shader.setFloatUniform("surface", .36f, .22f, .38f, -.55f);
        shader.setFloatUniform("corners",60,60,60,60);
        shader.setFloatUniform("lensParams",19f,.60f,.48f,1);
        android.graphics.RenderNode node = new android.graphics.RenderNode("optical carrier");
        GlassLens lens = new GlassLens();
        GlassStyle style = new GlassStyle();
        try {
            for (int width : new int[]{120, 236, 768}) {
                node.setPosition(0, 0, width, 120);
                shader.setFloatUniform("halfSize", width / 2f, 60);
                node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"content"));
                Canvas canvas = node.beginRecording(width,120);
                try {
                    lens.draw(canvas, width / 2f, 60, width, 120, 1, 1, .7f, 0, 0, 0,
                        GlassLens.BASE, style, 2, local -> local.drawColor(Color.BLUE));
                } finally { node.endRecording(); }
                assertTrue(node.hasDisplayList());
            }
        } finally {
            lens.release();
            node.discardDisplayList();
        }
    }

    @Test public void knownSceneRefractsAndRecoveryNeverReusesOldFrame() {
        Bitmap image = Bitmap.createBitmap(256, 120, Bitmap.Config.ARGB_8888);
        Canvas out = new Canvas(image);
        GlassLens lens = new GlassLens();
        GlassStyle style = new GlassStyle().radius(34f);
        style.quality = GlassStyle.Quality.STANDARD;
        style.material = .24f;
        style.smoothing = .5f;
        style.frost = .3f;
        style.ambient = false;
        try {
            for (int color : new int[]{Color.RED, Color.BLUE}) {
                Picture scene = new Picture();
                Canvas src = scene.beginRecording(256,120);
                src.drawColor(color);
                Paint line = new Paint();
                line.setColor(Color.YELLOW);
                src.drawRect(24,0,30,120,line);
                scene.endRecording();
                image.eraseColor(Color.TRANSPARENT);
                lens.draw(out,128,60,220,84,1,1,.7f,0,0,0,GlassLens.PANEL,style,1,
                    local -> local.drawPicture(scene));
                int center = image.getPixel(128,60);
                assertTrue(Color.alpha(center)>220);
                assertEquals(color==Color.RED, Color.red(center)>Color.blue(center));
                assertEquals(0, Color.alpha(image.getPixel(18,18)));
                assertEquals(0, Color.alpha(image.getPixel(0,0)));
            }
            image.eraseColor(Color.TRANSPARENT);
            lens.draw(out,128,60,220,84,1,1,.7f,0,0,0,GlassLens.PANEL,style,1,
                local -> {throw new IllegalStateException("scene detached");});
            int center = image.getPixel(128,60);
            assertTrue(Math.abs(Color.red(center)-Color.blue(center))<65);
            assertEquals(0, Color.alpha(image.getPixel(0,0)));
        } finally {
            lens.release();
            image.recycle();
        }
    }

    @Test public void dockDragRespectsDisabledAndActionSlotsAndRestoresAfterCancel() {
        GlassMotion motion = new GlassMotion(GlassMotion.TABS);
        GlassLens base = new GlassLens();
        GlassStrip strip = new GlassStrip(motion,base);
        GlassStyle style = new GlassStyle();
        try {
            strip.resize(6);
            for (int i=0;i<6;i++) strip.slot(i, i*70,70,i!=2,i==4);
            strip.sync(0);
            assertFalse(strip.available(2));
            assertFalse(strip.available(4));
            assertTrue(strip.begin(35,0,style));
            strip.move(385,350);
            assertEquals(-1,strip.finish(385,false,0,style));
            strip.sync(0);
            assertTrue(strip.begin(35,0,style));
            strip.move(385,350);
            assertEquals(5,strip.finish(385,true,0,style));
            strip.sync(5);
            assertTrue(strip.begin(385,5,style));
            assertEquals(5,strip.finish(385,true,5,style));
        } finally { strip.release();base.release(); }
    }
}
