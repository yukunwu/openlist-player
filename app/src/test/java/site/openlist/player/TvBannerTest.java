package site.openlist.player;

import java.io.File;
import java.io.DataInputStream;
import java.io.FileInputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import static org.junit.Assert.*;

public class TvBannerTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    @Test public void legacyBannerIsOpaqueFullBleedSixteenByNine() throws Exception {
        try (DataInputStream png = new DataInputStream(new FileInputStream("src/main/res/drawable-nodpi/tv_banner.png"))) {
            assertEquals(0x89504e470d0a1a0aL, png.readLong());
            assertEquals(13, png.readInt()); assertEquals(0x49484452, png.readInt());
            assertEquals(640, png.readInt()); assertEquals(360, png.readInt());
            assertEquals(8, png.readUnsignedByte());
            assertEquals(2, png.readUnsignedByte()); // PNG RGB, no alpha channel.
        }
        assertFalse(new File("src/main/res/drawable/tv_banner.xml").exists());
        assertTrue(new File("src/main/res/drawable/app_icon.xml").exists());
    }

    @Test public void applicationAndLeanbackActivityDeclareBanner() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Element root = factory.newDocumentBuilder().parse(new File("src/main/AndroidManifest.xml")).getDocumentElement();
        Element app = (Element) root.getElementsByTagName("application").item(0);
        assertEquals("@drawable/tv_banner", app.getAttributeNS(ANDROID, "banner"));
        NodeList activities = app.getElementsByTagName("activity");
        boolean found = false;
        for (int i = 0; i < activities.getLength(); i++) {
            Element activity = (Element) activities.item(i);
            if (!".MainActivity".equals(activity.getAttributeNS(ANDROID, "name"))) continue;
            assertEquals("@drawable/tv_banner", activity.getAttributeNS(ANDROID, "banner"));
            NodeList categories = activity.getElementsByTagName("category");
            for (int n = 0; n < categories.getLength(); n++)
                if ("android.intent.category.LEANBACK_LAUNCHER".equals(((Element) categories.item(n)).getAttributeNS(ANDROID, "name"))) found = true;
        }
        assertTrue(found);
    }
}
