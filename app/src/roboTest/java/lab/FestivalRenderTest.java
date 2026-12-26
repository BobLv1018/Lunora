package lab;

import com.lladlam.melox.ui.discovery.FestivalKt;
import java.time.LocalDate;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 35}, manifest = Config.NONE)
public class FestivalRenderTest {
    private static void check(String date, String title) {
        assertTrue(date, FestivalKt.festivalOn(LocalDate.parse(date)).getWish().startsWith(title));
    }

    @Test public void chineseCalendarHandlesShortAndLongMonths() {
        check("2025-01-28","除夕");
        check("2026-02-16","除夕");
        check("2026-02-17","春节");
        check("2026-09-25","中秋");
        check("2026-12-24","平安夜");
        check("2027-02-06","春节");
        check("2027-02-05","除夕");
        check("2027-02-20","元宵");
        assertNull(FestivalKt.festivalOn(LocalDate.parse("2027-02-21")));
        check("2024-02-09","除夕");
    }
}
