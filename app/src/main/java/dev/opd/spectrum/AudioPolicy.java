package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import java.io.StringReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/** Validate the full document, but splice only the two lists and the version. */
final class AudioPolicy {
    private static final String DIRECT = "aaudio-compatible-apps", RAW = "ull-compatible-apps";
    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+");
    private static final Pattern ENTRY = Pattern.compile("<name>([^<]+)</name>\\s*<attribute>([01])</attribute>");
    private final String xml;
    private final Set<String> direct, raw, reserved = new HashSet<>();
    final long version;

    AudioPolicy(byte[] bytes) throws IOException {
        xml = new String(bytes, StandardCharsets.UTF_8);
        if (bytes.length > 1048576 || !Arrays.equals(bytes, bytes()) || xml.contains("<!DOCTYPE")
                || xml.contains("<!ENTITY") || xml.contains("<![CDATA[")) throw invalid();
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setExpandEntityReferences(false);
            Element root = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml))).getDocumentElement();
            if (!root.getTagName().equals("filter-conf")
                    || !section(root, "filter-name").equals("Multimedia_Daemon_List")) throw invalid();
            version = Long.parseLong(section(root, "version"));
            if (version < 1) throw invalid();
            direct = entries(section(root, DIRECT));
            raw = entries(section(root, RAW));
        } catch (SAXException | ParserConfigurationException | NumberFormatException e) {
            throw invalid();
        }
    }

    private static IOException invalid() {
        return new IOException(tr("오디오 정책 형식을 확인할 수 없어 변경하지 않습니다."));
    }

    private String section(Element root, String tag) throws IOException {
        NodeList nodes = root.getElementsByTagName(tag);
        String start = "<" + tag + ">", end = "</" + tag + ">";
        int a = xml.indexOf(start), b = xml.indexOf(end);
        if (nodes.getLength() != 1 || nodes.item(0).getParentNode() != root || a < 0 || b < a + start.length()
                || a != xml.lastIndexOf(start) || b != xml.lastIndexOf(end)) throw invalid();
        return xml.substring(a + start.length(), b);
    }

    private Set<String> entries(String body) throws IOException {
        Set<String> packages = new HashSet<>();
        Matcher match = ENTRY.matcher(body);
        int offset = 0;
        while (match.find()) {
            String name = match.group(1);
            if (!body.substring(offset, match.start()).isBlank() || !validPackage(name) || !packages.add(name)) throw invalid();
            if (match.group(2).equals("1")) reserved.add(name);
            offset = match.end();
        }
        if (!body.substring(offset).isBlank()) throw invalid();
        return packages;
    }

    static boolean validPackage(String name) {
        return PACKAGE.matcher(name).matches();
    }

    /** How many of the two lists allow the app, or -1 when the maker set a special attribute. */
    int level(String name) {
        if (!validPackage(name) || reserved.contains(name)) return -1;
        return (direct.contains(name) ? 1 : 0) + (raw.contains(name) ? 1 : 0);
    }

    boolean sameApps(AudioPolicy other) {
        return direct.equals(other.direct) && raw.equals(other.raw) && reserved.equals(other.reserved);
    }

    /** The apps with another entry than in the original, and whether they are allowed now. */
    Map<String, Boolean> changes(AudioPolicy original) {
        Map<String, Boolean> changes = new TreeMap<>();
        for (AudioPolicy side : new AudioPolicy[]{this, original})
            for (Set<String> list : List.of(side.direct, side.raw))
                for (String app : list) if (level(app) != original.level(app)) changes.put(app, level(app) == 2);
        return changes;
    }

    AudioPolicy with(String name, boolean on) throws IOException {
        if (level(name) < 0 || version == Long.MAX_VALUE) throw invalid();
        String result = xml.replace("<version>" + version + "</version>", "<version>" + (version + 1) + "</version>");
        Pattern entry = Pattern.compile("<name>" + Pattern.quote(name) + "</name>\\s*<attribute>0</attribute>\\s*");
        for (String tag : new String[]{DIRECT, RAW}) {
            int start = result.indexOf("<" + tag + ">") + tag.length() + 2, end = result.indexOf("</" + tag + ">");
            String body = entry.matcher(result.substring(start, end)).replaceFirst("");
            if (on) body += "<name>" + name + "</name><attribute>0</attribute>\n";
            result = result.substring(0, start) + body + result.substring(end);
        }
        AudioPolicy next = new AudioPolicy(result.getBytes(StandardCharsets.UTF_8));
        if (next.version != version + 1 || next.level(name) != (on ? 2 : 0) || !others(name).equals(next.others(name))) throw invalid();
        return next;
    }

    private Set<String> others(String name) {
        Set<String> all = new HashSet<>();
        for (String app : direct) if (!app.equals(name)) all.add("a " + app);
        for (String app : raw) if (!app.equals(name)) all.add("u " + app);
        for (String app : reserved) all.add("r " + app);
        return all;
    }

    byte[] bytes() { return xml.getBytes(StandardCharsets.UTF_8); }

    String digest() {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes()));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
