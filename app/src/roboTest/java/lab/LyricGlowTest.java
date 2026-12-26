package lab;

import android.app.Application;
import android.graphics.*;
import com.lladlam.melox.playback.PlaybackTrackIdentity;
import com.lladlam.melox.core.music.model.MusicResourceId;
import com.lladlam.melox.ui.player.*;
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import java.util.Arrays;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28,35}, application=Application.class, manifest=Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LyricGlowTest {
    @Test public void rememberedSourceDoesNotLeakToOtherSongs() {
        Application app = RuntimeEnvironment.getApplication();
        SongLyricChoices choices = SongLyricChoices.INSTANCE;
        choices.initialize(app);
        MusicResourceId first = PlaybackTrackIdentity.INSTANCE.decode("128");
        MusicResourceId second = PlaybackTrackIdentity.INSTANCE.decode("129");
        String original = choices.lookup(second);
        choices.change(first, "Kugou");
        choices.initialize(app);
        assertEquals("Kugou", choices.lookup(first));
        assertEquals(original, choices.lookup(second));
        choices.change(first, "invalid");
        assertEquals("Kugou", choices.choice(first));
        choices.change(first, "");
        assertEquals(original, choices.lookup(first));
    }

    @Test public void gradientCrossesInkAndRewindsWithoutLightingNextRow() {
        SweepCell word = new SweepCell(0, 10, 110, 20, 820, 2, 2, false);
        SweepCell next = new SweepCell(1, 10, 110, 820, 1420, 2, 2, false);
        java.util.List<SweepRun> runs = LyricSweepKt.sweepLayout(Arrays.asList(word,next),24);
        Bitmap image = Bitmap.createBitmap(120, 60, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        LinearGradient gradient = new LinearGradient(0,0,1,0,
            new int[]{Color.WHITE,0x55ffffff,0x00ffffff},new float[]{0,.5f,1},Shader.TileMode.CLAMP);
        Paint paint = new Paint();
        Matrix matrix = new Matrix();
        for (int time : new int[]{1421,0,420,819,420}) {
            image.eraseColor(Color.BLACK);
            for (int i=0;i<2;i++) {
                SweepRun run = runs.get(i);
                run.sample(time);
                matrix.setScale(run.getEdge()-run.getSolid(),1);
                matrix.postTranslate(run.getSolid(),0);
                gradient.setLocalMatrix(matrix);
                paint.setShader(gradient);
                canvas.drawRect(10, 30*i,110,30*i+24,paint);
            }
            if (time==0) assertEquals(Color.BLACK, image.getPixel(12,12));
            if (time==420) {
                int mid = Color.red(image.getPixel(60,12));
                assertTrue(mid > 0 && mid < 255);
                assertEquals(Color.WHITE,image.getPixel(24,12));
                assertEquals(Color.BLACK,image.getPixel(96,12));
            }
            assertEquals(time<820 ? Color.BLACK : Color.WHITE,image.getPixel(80,42));
        }
    }
}
