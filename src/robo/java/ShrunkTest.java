import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.PixelCopy;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import local.powerexempt.app.MainActivity;
import static org.junit.Assert.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowChoreographer;

/** 从压缩后的界面发起读取。在每次换页前核对实际跑完的查询，包括重复的底层命令。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShrunkTest {
    private MainActivity activity;
    private ActivityController<MainActivity> controller;
    private List<String> expected;
    private final Path log = Path.of(System.getProperty("queryLog"));

    @Test
    public void readsThroughRoot() throws Exception {
        expected = new ArrayList<>(Files.readAllLines(Path.of(System.getProperty("expectedCommands"))));
        assertEquals(28, expected.size());
        assertEquals(26L, expected.stream().distinct().count());
        assertEquals(List.of("dumpsys batterystats --history", "logcat -b events -d -v epoch", "dumpsys meminfo -c"), expected.subList(25, 28));
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(100));
        // 下面对着中文界面找字；模拟环境默认是英文系统，界面会跟着变成英文。压缩后的包里改不了名字的只有系统语言。
        RuntimeEnvironment.setQualifiers("zh-rCN-w424dp-h622dp-port-notnight-mdpi");
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE);
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        activity = controller.get();
        pass(3);
        shot("压缩-1-打开");
        tap(280, 391);
        waitForQueries("概览", 25);
        shot("压缩-2-概览");
        tap(252, 588);
        waitForQueries("时间线", 26);
        shot("压缩-3-时间线");
        tap(170, 588);
        pass(1);
        tap(200, 315);
        pass(1);
        tap(362, 585);
        waitForQueries("进程", 28);
        shot("压缩-4-进程");
        assertCommands("进程截图后", 28);
        reopensAfterBeingKilled();
        System.out.println("压缩测试通过，28 次查询、26 种底层命令，含进程日志和内存；重开后自动重读 25 条。");
    }

    /** 在后台被系统回收后再打开：界面状态真的写成字节再读回来。少留了 Parcelable 的 CREATOR 时，这里会闪退。 */
    private void reopensAfterBeingKilled() throws Exception {
        Bundle state = new Bundle();
        controller.pause().stop().saveInstanceState(state).destroy();
        Parcel out = Parcel.obtain();
        out.writeBundle(state);
        byte[] bytes = out.marshall();
        out.recycle();
        assertTrue("应当存下了界面状态", bytes.length > 100);
        Parcel in = Parcel.obtain();
        in.unmarshall(bytes, 0, bytes.length);
        in.setDataPosition(0);
        controller = Robolectric.buildActivity(MainActivity.class).setup(in.readBundle(MainActivity.class.getClassLoader()));
        activity = controller.get();
        // root 读成过，再打开不用点，自动重读首屏那 25 条。
        for (int i = 0; i < 25; i++) expected.add(expected.get(i));
        waitForQueries("重开", 53);
        shot("压缩-5-回收后重开");
        in.recycle();
    }

    private void waitForQueries(String page, int count) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (System.nanoTime() < deadline) {
            var lines = Files.readAllLines(log);
            if (lines.size() >= count || lines.stream().anyMatch(s -> s.startsWith("ERROR "))) break;
            pass(1);
        }
        // 最后一行记录写完后，解析、主线程更新和界面动画还需要一点时间。
        pass(3);
        assertCommands(page, count);
    }

    private void assertCommands(String page, int count) throws Exception {
        var actual = Files.readAllLines(log);
        assertEquals(page + "实际完成的查询数", count, actual.size());
        assertEquals(page + "实际命令", expected.subList(0, count).stream().sorted().toList(), actual.stream().sorted().toList());
    }

    /** 后台的活要真等，界面的钟要手动拨。 */
    private void pass(int seconds) throws Exception {
        for (int i = 0; i < seconds * 4; i++) {
            Thread.sleep(150);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        }
    }

    private void tap(float x, float y) {
        long now = SystemClock.uptimeMillis();
        for (int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(now, now + action * 40, action, x, y, 0);
            activity.dispatchTouchEvent(event);
            event.recycle();
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60));
        }
    }

    private void shot(String name) throws Exception {
        var view = activity.getWindow().getDecorView();
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        var result = new AtomicInteger(-1);
        PixelCopy.request(activity.getWindow(), new Rect(0, 0, view.getWidth(), view.getHeight()), bitmap, result::set, new Handler(Looper.getMainLooper()));
        for (int attempt = 0; attempt < 5 && result.get() < 0; attempt++) pass(1);
        assertEquals(name + " PixelCopy", PixelCopy.SUCCESS, result.get());
        try (var out = new FileOutputStream(System.getProperty("shots") + "/" + name + ".png")) {
            assertTrue(name + " PNG", bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        } finally {
            bitmap.recycle();
        }
    }
}
