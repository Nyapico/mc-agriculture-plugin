import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * Generates 26 16x16 RGBA textures for the Agriculture resource pack.
 * Usage: java TexGen <outItemDir> <outBlockDir>
 *
 * <p><b>注意: 現行の8作物構成では実行しないこと。</b>
 * これは初期4作物（トマト/トウモロコシ/イチゴ/黄金小麦）の平面テクスチャ用ジェネレータで、
 * 走らせると block/*.png と item/*.png を上書きし、手描きの3Dモデル用テクスチャを壊す。
 * 今も有効なのは fertilizer のアイコン生成だけ。</p>
 */
public class TexGen {

    static File itemDir, blockDir;
    static int count = 0;

    public static void main(String[] args) throws Exception {
        itemDir = new File(args[0]);
        blockDir = new File(args[1]);
        itemDir.mkdirs();
        blockDir.mkdirs();

        items();
        crops();
        System.out.println("Generated " + count + " textures.");
    }

    // ---------- helpers ----------

    static Map<Character, Integer> pal(Object... kv) {
        Map<Character, Integer> m = new HashMap<>();
        m.put('.', 0x00000000);
        for (int i = 0; i < kv.length; i += 2) {
            m.put((Character) kv[i], 0xFF000000 | (Integer) kv[i + 1]);
        }
        return m;
    }

    static BufferedImage render(String[] rows, Map<Character, Integer> pal) {
        if (rows.length != 16) throw new IllegalStateException("rows=" + rows.length);
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) {
            if (rows[y].length() != 16)
                throw new IllegalStateException("row " + y + " len=" + rows[y].length() + " [" + rows[y] + "]");
            for (int x = 0; x < 16; x++) {
                char c = rows[y].charAt(x);
                Integer col = pal.get(c);
                if (col == null) throw new IllegalStateException("unknown char '" + c + "' at " + x + "," + y);
                img.setRGB(x, y, col);
            }
        }
        return img;
    }

    static void save(BufferedImage img, File dir, String name) throws Exception {
        ImageIO.write(img, "png", new File(dir, name + ".png"));
        count++;
        System.out.println("  " + name + ".png");
    }

    static void item(String name, String[] rows, Map<Character, Integer> pal) throws Exception {
        save(render(rows, pal), itemDir, name);
    }

    static void block(String name, String[] rows, Map<Character, Integer> pal) throws Exception {
        save(render(rows, pal), blockDir, name);
    }

    /** Paint one small seed (3x3) at x,y into image. */
    static void seed(BufferedImage img, int x, int y, int base, int hi, int dark) {
        int B = 0xFF000000 | base, H = 0xFF000000 | hi, D = 0xFF000000 | dark;
        img.setRGB(x + 1, y, D);
        img.setRGB(x + 2, y, B);
        img.setRGB(x, y + 1, D);
        img.setRGB(x + 1, y + 1, H);
        img.setRGB(x + 2, y + 1, B);
        img.setRGB(x + 1, y + 2, B);
        img.setRGB(x + 2, y + 2, D);
    }

    static BufferedImage seedsBase(int base, int hi, int dark) {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        seed(img, 3, 3, base, hi, dark);
        seed(img, 9, 2, base, hi, dark);
        seed(img, 5, 7, base, hi, dark);
        seed(img, 11, 8, base, hi, dark);
        seed(img, 7, 11, base, hi, dark);
        return img;
    }

    static void px(BufferedImage img, int x, int y, int rgb) {
        img.setRGB(x, y, 0xFF000000 | rgb);
    }

    // ---------- item textures ----------

    static void items() throws Exception {
        // --- seeds (procedural) ---
        save(seedsBase(0xC9553F, 0xE8917C, 0x7E3020), itemDir, "tomato_seeds");
        save(seedsBase(0xE8B830, 0xF7DA6E, 0x9C731B), itemDir, "corn_seeds");
        BufferedImage sb = seedsBase(0xEFE6D0, 0xFFFFFF, 0xA89B7E);
        // little green sprig on strawberry seeds
        px(sb, 4, 1, 0x58B15B); px(sb, 5, 2, 0x2F7D32);
        px(sb, 12, 6, 0x58B15B); px(sb, 13, 7, 0x2F7D32);
        save(sb, itemDir, "strawberry_seeds");
        BufferedImage gs = seedsBase(0xF2C230, 0xFFF3A0, 0xA07708);
        // sparkles
        px(gs, 1, 1, 0xFFFFF0); px(gs, 13, 3, 0xFFFFF0);
        px(gs, 2, 12, 0xFFFFF0); px(gs, 14, 11, 0xFFFFF0);
        px(gs, 12, 13, 0xFFF3A0);
        save(gs, itemDir, "golden_wheat_seeds");

        // --- tomato ---
        item("tomato", new String[] {
            "................",
            ".......gG.......",
            "......gG........",
            "....ooGGoo......",
            "...oRRgGgRRo....",
            "..oRrRGGRRRRo...",
            "..oRrrRRRRRRo...",
            ".oRrRRRRRRRRdo..",
            ".oRrRRRRRRRRdo..",
            ".oRRRRRRRRRddo..",
            ".oRRRRRRRRRddo..",
            "..oRRRRRRRddo...",
            "..odRRRRRddo....",
            "...odddddddo....",
            "....ooooooo.....",
            "................"
        }, pal('o', 0x7A1010, 'R', 0xE23B2E, 'r', 0xF57A6B, 'd', 0xA82318,
               'G', 0x2E7D32, 'g', 0x66BB6A));

        // --- corn (cob with husk leaves at base) ---
        item("corn", new String[] {
            "................",
            "......oo........",
            ".....oyyo.......",
            "....oyYYyo......",
            "....oYyYYo......",
            "....oYYyYo......",
            "....oYyYYo......",
            "....oYYyYo......",
            "...LoYyYYoL.....",
            "...LLoYYoLl.....",
            "..LlLoYyoLLl....",
            "..LLlLooLlLL....",
            "...lLLLLLLl.....",
            "....lLLLLl......",
            ".....lLLl.......",
            "................"
        }, pal('o', 0x8A5A12, 'Y', 0xF2C230, 'y', 0xFCE97C,
               'L', 0x3E7C1F, 'l', 0x7CB342));

        // --- strawberry ---
        item("strawberry", new String[] {
            "................",
            ".......g........",
            "...g...G...g....",
            "....gGGGGGg.....",
            "...oGGgGgGGo....",
            "..oRRGGGGGRRo...",
            "..oRrRRRRRRRo...",
            ".oRrRQRRQRRRdo..",
            ".oRrRRRRRRRQdo..",
            ".oRQRRQRRQRRdo..",
            "..oRRRRRRRRdo...",
            "..oRQRRQRRQdo...",
            "...oRRRRRRdo....",
            "....oRQRRdo.....",
            ".....oRRdo......",
            "......ood......."
        }, pal('o', 0x7C1024, 'R', 0xE0314B, 'r', 0xFF7B92, 'd', 0xA31232,
               'Q', 0xFCE97C, 'G', 0x2F7D32, 'g', 0x58B15B));

        // --- golden wheat (sheaf) ---
        item("golden_wheat", new String[] {
            ".....g..h.......",
            "....gGghGh......",
            "....gGghGh......",
            ".....G..G.......",
            "..h..G..G..g....",
            ".hGh.G..G.gGg...",
            ".hGh.G..G.gGg...",
            "..G...G.G..G....",
            "..G...GG...G....",
            "...G..GG..G.....",
            "....BBBBBB......",
            "...BGGGGGGB.....",
            "....BBBBBB......",
            "....G.GG.G......",
            "...G..GG..G.....",
            "..G...G.G...G..."
        }, pal('o', 0x8A6410, 'G', 0xD9A62E, 'g', 0xF2CE55, 'h', 0xFFF0A0,
               'B', 0x8B5A2B));

        // --- golden bread ---
        item("golden_bread", new String[] {
            "................",
            "................",
            "....+...........",
            "..........+.....",
            "....ooooooo.....",
            "..oocccccccoo...",
            ".occcSccScccco..",
            ".oCccccccccCCo..",
            ".oCCcSccSccCDo..",
            ".oCCCCCCCCCDDo..",
            "..oCCCCCCCDDo...",
            "...ooCCCDDoo....",
            ".....ooooo......",
            ".........+......",
            "................",
            "................"
        }, pal('o', 0x7A4E12, 'C', 0xE0A63C, 'c', 0xF6D77A, 'D', 0xA9741F,
               'S', 0xF7E9B8, '+', 0xFFFFF0));

        // --- fertilizer (brown sack with green cross) ---
        item("fertilizer", new String[] {
            "................",
            ".......oo.......",
            "......obbo......",
            ".......oo.......",
            ".....oobboo.....",
            "....obbbbbbo....",
            "...obbBBBBbdo...",
            "..obBBBGGBBBdo..",
            "..obBBGGGGBBdo..",
            "..obBBGgGGBBdo..",
            "..obBBBGGBBBdo..",
            "..obBBBBBBBBdo..",
            "..obBBBBBBBddo..",
            "...obBBBBBddo...",
            "....odddddoo....",
            ".....ooooo......"
        }, pal('o', 0x5B3A1E, 'B', 0x9C6B3C, 'b', 0xB98850, 'd', 0x7A4E28,
               'G', 0x3DA13D, 'g', 0x66C766));
    }

    // ---------- crop (cross) textures ----------

    static final String[] STAGE0 = {
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        ".......l........",
        "..l....L....l...",
        "..L....S....L...",
        "..S....S....S...",
        "..S....S....S...",
        "..s....s....s..."
    };

    static final String[] STAGE1 = {
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "......l.........",
        "..l...L....l....",
        "..L...S....L....",
        ".lLS..Sl..lLS...",
        "..LSl.SL...SL...",
        "...S.lS....S....",
        "...S..S....S....",
        "...S..S....S....",
        "...s..s....s...."
    };

    static final String[] STAGE2 = {
        "................",
        "................",
        "................",
        "......l.........",
        "..l...L....l....",
        "..L..lS....L....",
        ".lL...S...lL....",
        "..LS.lSl...LS...",
        ".l.S..S.l..S....",
        "..lLS.SL..lLS...",
        "...S.lS....S....",
        "..lLS.S.l..SL...",
        "...S..SL...S....",
        "...S..S....S....",
        "...S..S....S....",
        "...s..s....s...."
    };

    static void crops() throws Exception {
        // greens per crop
        Map<Character, Integer> tomatoPal = pal('S', 0x2A7A31, 's', 0x4CAF50, 'L', 0x1E6B24, 'l', 0x3F9E46,
                'R', 0xE23B2E, 'r', 0xF57A6B);
        Map<Character, Integer> cornPal = pal('S', 0x558B2F, 's', 0x8BC34A, 'L', 0x4C8C1E, 'l', 0x7CB342,
                'Y', 0xF2C230, 'y', 0xFCE97C);
        Map<Character, Integer> strawPal = pal('S', 0x38883B, 's', 0x66BB6A, 'L', 0x2F7D32, 'l', 0x58B15B,
                'R', 0xE0314B, 'r', 0xFF7B92, 'W', 0xFFFFFF, 'w', 0xFCE97C);

        for (int k = 0; k < 3; k++) {
            String[] base = k == 0 ? STAGE0 : k == 1 ? STAGE1 : STAGE2;
            block("tomato_stage" + k, base, tomatoPal);
            block("corn_stage" + k, base, cornPal);
            block("strawberry_stage" + k, base, strawPal);
        }

        // tomato stage3: bushy plant with red fruit clusters
        block("tomato_stage3", new String[] {
            "................",
            "................",
            "................",
            "......l.........",
            "..l...L....l....",
            "..L..lS.RR.L....",
            ".lL.RRS.Rr.L....",
            "..L.RrSl...LS...",
            ".lRRS.S.RR.S....",
            "..RrS.SLRr.LS...",
            "..RRSlS....S....",
            "..lLS.S.RR.SL...",
            "...S..SLRr.S....",
            "..RRS.S....S....",
            "..Rr..S....S....",
            "...s..s....s...."
        }, tomatoPal);

        // corn stage3: tall stalks with yellow ears
        block("corn_stage3", new String[] {
            "................",
            "......l.........",
            "..l...L....l....",
            "..L...S....l....",
            ".lL...S...lL....",
            "..L.YyS....L....",
            "..LYYyS.l..LS...",
            "..LYYS..Yy.S....",
            ".l.YYS..YY.LS...",
            "..lLS.S.YYlS....",
            "...S.lS.YY.S....",
            "..lLS.S....SL...",
            "...S..SL...S....",
            "...S..S....S....",
            "...S..S....S....",
            "...s..s....s...."
        }, cornPal);

        // strawberry stage3: white flowers on top, red berries at the bottom
        block("strawberry_stage3", new String[] {
            "................",
            "................",
            "......W.........",
            "..W..wWw...W....",
            ".wWw..W...wWw...",
            "..W..lS....W....",
            ".lL...S...lL....",
            "..LS.lSl...LS...",
            ".l.S..S.l..S....",
            "..lLS.SL..lLS...",
            "...S.lS....S....",
            "..RRS.S.RR.SL...",
            "..RrS.SLRr.S....",
            "..RR..S.RR.S....",
            "...S..S....S....",
            "...s..s....s...."
        }, strawPal);

        // ---- golden wheat: vanilla-wheat style vertical stalks ----
        Map<Character, Integer> wheatYoung = pal('S', 0x9BA53A, 's', 0xC4CC6A, 'l', 0xC4CC6A,
                'G', 0xC9B23A, 'g', 0xE3D06A);
        Map<Character, Integer> wheatGold = pal('S', 0xC9A227, 's', 0xE3C255,
                'G', 0xD9A62E, 'g', 0xF2CE55, 'h', 0xFFF3A6);

        block("golden_wheat_stage0", new String[] {
            "................",
            "................",
            "................",
            "................",
            "................",
            "................",
            "................",
            "................",
            "................",
            "................",
            "................",
            "................",
            "..s..s..s..s....",
            "..S..S..S..S....",
            "..S..S..S..S....",
            "..s..s..s..s...."
        }, wheatYoung);

        block("golden_wheat_stage1", new String[] {
            "................",
            "................",
            "................",
            "................",
            "................",
            "................",
            "................",
            "................",
            "..s..s..s..s....",
            "..S..S..S..S....",
            "..Sl.S..Sl.S....",
            "..S..S.lS..S....",
            "..S.lS..S..Sl...",
            "..S..S..S..S....",
            "..S..S..S..S....",
            "..s..s..s..s...."
        }, wheatYoung);

        block("golden_wheat_stage2", new String[] {
            "................",
            "................",
            "................",
            "................",
            "..g..g..g..g....",
            "..G..G..G..G....",
            "..G..G..G..G....",
            "..S..S..S..S....",
            "..Sl.S..Sl.S....",
            "..S..S.lS..S....",
            "..S.lS..S..Sl...",
            "..S..S..S..S....",
            "..S..S..S..S....",
            "..S..S..S..S....",
            "..S..S..S..S....",
            "..s..s..s..s...."
        }, wheatYoung);

        block("golden_wheat_stage3", new String[] {
            "..h..h..h..h....",
            "..gG.gG.gG.gG...",
            "..Gg.Gg.Gg.Gg...",
            "..gG.gG.gG.gG...",
            "..Gg.Gg.Gg.Gg...",
            "..G..G..G..G....",
            "..S..S..S..S....",
            "..S..S..S..S....",
            "..S..S..S..S....",
            "..S..S..S..S....",
            "..S..S..S..S....",
            "..S..S..S..S....",
            "..S..S..S..S....",
            "..S..S..S..S....",
            "..S..S..S..S....",
            "..s..s..s..s...."
        }, wheatGold);
    }
}
