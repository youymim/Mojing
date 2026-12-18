import android.graphics.Bitmap;
import android.graphics.Canvas;
import cn.mojing.data.BoardExportKt;
import cn.mojing.data.BoardSize;
import cn.mojing.data.Excerpt;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import cn.mojing.editor.PdfTiles;
import cn.mojing.editor.ExcerptLayer;
import cn.mojing.core.Box;
import java.io.File;

/** Optional headless Android runtime check for the calibration PDF made by fixture.py. */
public final class PageProbe {
    static void blueCross(Bitmap b, int x, int y) {
        int p=b.getPixel(x,y);
        if (Color.blue(p)-Color.red(p)<35 || Color.red(p)>185) {
            throw new AssertionError("registration mark missing, pixel "+Integer.toHexString(p));
        }
    }
    public static void main(String[] args) throws Exception {
        ParcelFileDescriptor fd=ParcelFileDescriptor.open(new File(args[0]),ParcelFileDescriptor.MODE_READ_ONLY);
        try (PdfRenderer pdf=new PdfRenderer(fd)) {
            if(pdf.getPageCount()!=1001) throw new AssertionError("page count");
            for(int i:new int[]{0,499,1000,1,998}) {
                try(PdfRenderer.Page pg=pdf.openPage(i)) {
                    int x=pg.getWidth()/2, y=pg.getHeight()/2;
                    Bitmap tile=PdfTiles.Companion.render$app_debug(pg,512,1,1,2f);
                    blueCross(tile,2*x-512,2*y-512);
                    if(tile.getPixel(4,4)!=Color.WHITE) throw new AssertionError("background");
                    tile.recycle();
                    Box area=new Box(x-64,y-64,x+64,y+64);
                    Bitmap excerpt=ExcerptLayer.Companion.preview(pg,area,262144);
                    blueCross(excerpt,256,256);
                    excerpt.recycle();
                    // Partial overlap at negative coordinates, crossing two output tile boundaries.
                    Excerpt cut=new Excerpt("c","p","b","origin",i,area,-40,-60,384,0);
                    Box selection=new Box(0,0,320,320);
                    Bitmap output=Bitmap.createBitmap(640,640,Bitmap.Config.ARGB_8888);
                    BoardExportKt.drawExcerptPage(new Canvas(output),selection,cut,new BoardSize(640,640,2),pg);
                    blueCross(output,304,264);
                    if(output.getPixel(4,4)!=Color.WHITE) throw new AssertionError("board background");
                    output.recycle();
                    System.out.println("PASS page="+(i+1)+" size="+pg.getWidth()+"x"+pg.getHeight()+" tile=2x excerpt=4x board=6x");
                }
            }
        }
        System.out.println("MOJING_RENDER_PASS");
    }
}
