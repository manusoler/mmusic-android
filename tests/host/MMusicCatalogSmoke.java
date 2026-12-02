package es.mmusic.android;

import org.xml.sax.helpers.AttributesImpl;
import java.util.List;

public final class MMusicCatalogSmoke {
    public static void main(String[] args) {
        CatalogItems catalog = new CatalogItems();
        Navidrome.Item first = item("same");
        catalog.append(List.of(first, item("two")));
        catalog.append(List.of(item("same"), item("three"), item("three")));
        check(catalog.nextOffset() == 5 && catalog.size() == 3 && catalog.get(0) == first
                && catalog.get(2).id.equals("three"), "overlapping pages");
        catalog.append(List.of(item("same")));
        check(catalog.nextOffset() == 6 && catalog.size() == 3, "offset advances by server count");
        for (int i = 0; i < 10_000; i++) catalog.append(List.of(item(Integer.toString(i))));
        check(catalog.size() == 10_003 && catalog.nextOffset() == 10_006
                && catalog.get(10_002).id.equals("9999"), "long catalog order");
        System.out.println("OK — catalog paging preserves order, removes duplicates and keeps server offsets.");
    }

    private static Navidrome.Item item(String id) {
        AttributesImpl attributes = new AttributesImpl();
        attributes.addAttribute("", "id", "id", "CDATA", id);
        return new Navidrome.Item(Navidrome.Kind.ALBUM, attributes);
    }

    private static void check(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }
}
