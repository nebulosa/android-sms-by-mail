package io.nebulosa.smsbymail.core;

import java.io.File;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** The app's own strings, read from res/ without Android. */
final class ResTexts implements Texts {
    final Map<String, String> strings = new TreeMap<>();

    /** @param folder "values" (English) or "values-es" */
    ResTexts(String folder) {
        try {
            plurals(folder);
            NodeList all = document(folder + "/strings.xml")
                    .getElementsByTagName("string");
            for (int i = 0; i < all.getLength(); i++) {
                Element e = (Element) all.item(i);
                strings.put(e.getAttribute("name"),
                        e.getTextContent().replace("\\n", "\n").replace("\\'", "'"));
            }
            strings.putIfAbsent("app_name", brand());
        } catch (Exception e) {
            throw new AssertionError("cannot read " + folder, e);
        }
    }

    /** Each form of a plural counts as a text of its own, "name#one". */
    private void plurals(String folder) throws Exception {
        NodeList all = document(folder + "/strings.xml").getElementsByTagName("plurals");
        for (int i = 0; i < all.getLength(); i++) {
            Element p = (Element) all.item(i);
            NodeList items = p.getElementsByTagName("item");
            for (int k = 0; k < items.getLength(); k++) {
                Element e = (Element) items.item(k);
                strings.put(p.getAttribute("name") + "#" + e.getAttribute("quantity"),
                        e.getTextContent());
            }
        }
    }

    /** The name of the app, which is written in one place for every language. */
    static String brand() throws Exception {
        NodeList all = document("values/brand.xml").getElementsByTagName("string");
        Check.same("app_name", ((Element) all.item(0)).getAttribute("name"));
        return all.item(0).getTextContent();
    }

    private static Document document(String path) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File(AllTests.res, path));
    }

    static Texts english() {
        return new ResTexts("values");
    }

    @Override
    public String get(Msg message, Object... args) {
        String s = strings.get(message.name());
        Check.that(s != null, "no text for " + message);
        s = s.replace(Texts.APP, strings.get("app_name"));
        return args.length == 0 ? s : String.format(Locale.US, s, args);
    }
}
