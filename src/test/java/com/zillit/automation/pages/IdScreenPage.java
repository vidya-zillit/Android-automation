package com.zillit.automation.pages;

import io.appium.java_client.android.AndroidDriver;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * Base for XML screens WITH resource ids (AD Dashboard, Supporting Artistes) that
 * still need the text helpers of {@link TextScreenPage}. Ids repeat across a
 * screen's hidden fragments / dialogs, so every lookup takes the DISPLAYED match.
 */
public abstract class IdScreenPage extends TextScreenPage {

    protected IdScreenPage(AndroidDriver driver) {
        super(driver);
    }

    public WebElement el(String id) {
        try {
            for (WebElement e : driver.findElements(byId(id))) {
                if (e.isDisplayed()) return e;
            }
        } catch (WebDriverException ignored) {
        }
        return null;
    }

    public boolean shown(String id, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        do {
            if (el(id) != null) return true;
            pause(300);
        } while (System.currentTimeMillis() < deadline);
        return false;
    }

    public String textOf(String id) {
        WebElement e = el(id);
        try {
            return e == null ? "" : String.valueOf(e.getText()).trim();
        } catch (WebDriverException x) {
            return "";
        }
    }

    public boolean tapId(String id) {
        return tap(byId(id), Duration.ofSeconds(5));
    }

    public List<String> texts(String id) {
        List<String> out = new ArrayList<>();
        try {
            for (WebElement e : driver.findElements(byId(id))) {
                String t = e.getText();
                if (t != null && !t.isBlank()) out.add(t.trim());
            }
        } catch (WebDriverException ignored) {
        }
        return out;
    }

    /** Waits for a list screen to settle: spinner gone, then rows / empty / error. */
    public boolean waitLoaded(Duration timeout, String... anyOfIds) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        pause(600);
        while (System.currentTimeMillis() < deadline) {
            if (el("progress") == null) {
                for (String id : anyOfIds) if (el(id) != null) return true;
                if (el("emptyView") != null || el("errorView") != null) return true;
            }
            pause(500);
        }
        return false;
    }

    /** Picks an option in a Spinner (by id) from its {@code android:id/text1} dropdown. */
    public boolean pickSpinner(String id, String option) {
        WebElement sp = el(id);
        if (sp == null) {
            scrollToId(id);
            sp = el(id);
        }
        if (sp == null) return false;
        try {
            sp.click();
            pause(1000);
            for (WebElement o : driver.findElements(io.appium.java_client.AppiumBy.id("android:id/text1"))) {
                if (option.equals(String.valueOf(o.getText()).trim())) {
                    o.click();
                    pause(700);
                    return true;
                }
            }
        } catch (WebDriverException ignored) {
        }
        back();
        return false;
    }

    public void typeIn(String id, String value) {
        if (el(id) == null) scrollToId(id);
        WebElement e = el(id);
        if (e == null) return;
        try {
            e.click();
            e.clear();
            if (!value.isEmpty()) e.sendKeys(value);
            hideKeyboard();
            pause(1000);
        } catch (WebDriverException ignored) {
        }
    }


    // ------------------------------------------------------------------ page-source reads (shared)
    //
    // Element lookups under a RecyclerView row (rv.findElements("./*") and then the row's ids) gave the first row's texts
    // for every row on the SM-A156E and the A001T (24 Nov: Asset Register read 1 of 4 cards, Account Hub dropped a vendor
    // that was on screen). Rows are read from one page-source snapshot instead, and tapped at their own bounds.

    protected static final XPathFactory XPF = XPathFactory.newInstance();
    protected static final Pattern NODE_BOUNDS = Pattern.compile("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]");

    /** The screen's hierarchy (UiAutomator2 page source), or null. */
    protected Document snapshot() {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(false);
            f.setExpandEntityReferences(false);
            String src = driver.getPageSource();
            try {
                return f.newDocumentBuilder().parse(new InputSource(new java.io.StringReader(src)));
            } catch (org.xml.sax.SAXException bad) {
                // A text or content-desc with a character XML 1.0 refuses (a control char, or its &#N; reference)
                // fails the whole parse, and every read off it would come back empty. Drop those and parse again.
                String clean = src.replaceAll("&#(0*([0-8]|1[124-9]|2[0-9]|3[01]));", "")
                        .replaceAll("&#x0*([0-8bBcCeEfF]|1[0-9a-fA-F]);", "")
                        .replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "");
                return f.newDocumentBuilder().parse(new InputSource(new java.io.StringReader(clean)));
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** XPath 1.0 test "the node's resource-id ends with :id/{id}" (any app package). */
    protected static String ridIs(String id) {
        String tail = ":id/" + id;
        return "substring(@resource-id, string-length(@resource-id) - " + (tail.length() - 1) + ") = '" + tail + "'";
    }

    protected static List<Element> nodes(Object scope, String xpath) {
        List<Element> out = new ArrayList<>();
        if (scope == null) return out;
        try {
            NodeList nl = (NodeList) XPF.newXPath().evaluate(xpath, scope, XPathConstants.NODESET);
            for (int i = 0; i < nl.getLength(); i++) if (nl.item(i) instanceof Element e) out.add(e);
        } catch (XPathExpressionException ignored) {
        }
        return out;
    }

    /** The text of the first node inside {@code row} with this id ("" when none). */
    protected static String textIn(Element row, String id) {
        List<Element> n = nodes(row, ".//*[" + ridIs(id) + "]");
        return n.isEmpty() ? "" : n.get(0).getAttribute("text").trim();
    }

    /** The rows of a list (its id) that hold a node with {@code innerId}, top to bottom. */
    protected static List<Element> rowNodes(Document d, String listId, String innerId) {
        return nodes(d, "//*[" + ridIs(listId) + "]/*[.//*[" + ridIs(innerId) + "]]");
    }

    /** Taps the centre of a snapshot node's bounds; false when it has none. */
    protected boolean tapNode(Element e) {
        Matcher m = NODE_BOUNDS.matcher(e == null ? "" : e.getAttribute("bounds"));
        if (!m.find()) return false;
        int x = (Integer.parseInt(m.group(1)) + Integer.parseInt(m.group(3))) / 2;
        int y = (Integer.parseInt(m.group(2)) + Integer.parseInt(m.group(4))) / 2;
        tapAt(x, y);
        return true;
    }
}
