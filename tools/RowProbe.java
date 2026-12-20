import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.SystemClock;
import android.util.LruCache;
import cn.mojing.core.Camera;
import cn.mojing.core.Frame;
import cn.mojing.core.PageId;
import cn.mojing.core.PageSize;
import cn.mojing.core.Pose;
import cn.mojing.editor.PdfTiles;
import java.io.File;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import kotlin.Unit;

/** Run the real tile worker and software Canvas on Android without a window.
 * Capture the same two pages first uncompressed and then with idle compaction.
 * A separate worker for each pass prevents reusing a previous pass's cache. */
public final class RowProbe {
    static final int WIDTH=1080, HEIGHT=800;
    static final List<Frame> PAGES=Arrays.asList(
        new Frame(new PageId("fixture",1),new PageSize(515,782),556,0),
        new Frame(new PageId("fixture",0),new PageSize(540,720),0,31));
    static final double[] SCALES={1.0,0.75};

    static int render(File file, boolean moving, Bitmap[] frames) throws Exception {
        AtomicInteger callbacks=new AtomicInteger();
        PdfTiles tiles=new PdfTiles(file,
            ()->{callbacks.incrementAndGet();return Unit.INSTANCE;},
            message->{throw new AssertionError(message);},
            (number,size)->{throw new AssertionError("unrequested size");});
        try {
            Field field=PdfTiles.class.getDeclaredField("images");
            field.setAccessible(true);
            LruCache<?,?> cache=(LruCache<?,?>)field.get(tiles);
            tiles.setMoving$app_debug(moving);
            Camera camera=new Camera(WIDTH,HEIGHT,1.0,new Pose(536,391,1));
            tiles.draw(new Canvas(frames[0]),camera,PAGES,Collections.emptyList(),Collections.emptyList());
            long deadline=SystemClock.elapsedRealtime()+90000;
            while(cache.putCount()<21 || callbacks.get()==0) {
                if(SystemClock.elapsedRealtime()>deadline) throw new AssertionError("timeout at "+cache.putCount());
                Thread.sleep(25);
            }
            if(cache.putCount()!=21 || cache.evictionCount()!=0 || tiles.getRasterPageOpens$app_debug()!=2)
                throw new AssertionError("expected 21 inserts, no eviction and two page opens");
            for(int i=0;i<SCALES.length;i++) {
                frames[i].eraseColor(Color.MAGENTA);
                camera.setPose(new Pose(536,391,SCALES[i]));
                tiles.draw(new Canvas(frames[i]),camera,PAGES,Collections.emptyList(),Collections.emptyList());
                if(frames[i].getPixel(552,400)!=Color.MAGENTA) throw new AssertionError("page gap");
            }
            int first=Color.red(frames[0].getPixel(283,409)), second=Color.red(frames[0].getPixel(826,409));
            if(first<5 || first>10 || second<13 || second>18)
                throw new AssertionError("page marks");
            return cache.size();
        } finally { tiles.close(); }
    }

    public static void main(String[] args) throws Exception {
        File pdf=new File(args[0]);
        Bitmap[] full=new Bitmap[SCALES.length], compact=new Bitmap[SCALES.length];
        for(int i=0;i<SCALES.length;i++) {
            full[i]=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
            compact[i]=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
        }
        int before=render(pdf,true,full), after=render(pdf,false,compact);
        System.out.println("blocks=21 fullBytes="+before+" compactBytes="+after);
        if(before!=(540*720+515*782)*4 || after>=before/2) throw new AssertionError("cache budget");
        for(int i=0;i<SCALES.length;i++) {
            if(!full[i].sameAs(compact[i])) throw new AssertionError("pixel mismatch at "+SCALES[i]);
            System.out.println("scale="+SCALES[i]+" compared="+(WIDTH*HEIGHT)+" mismatch=0");
            full[i].recycle();
            compact[i].recycle();
        }
        System.out.println("MOJING_ROWS_PASS");
    }
}
