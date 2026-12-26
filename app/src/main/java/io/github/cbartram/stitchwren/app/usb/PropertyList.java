// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Reads an XML property list into maps, lists, strings, longs and booleans. The input is untrusted: nothing outside
 * of it is loaded, neither the DTD that it names nor an entity, and a document that declares its own entities is
 * refused.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class PropertyList {
    private static final int MAX_DEPTH = 32;

    static Map<?, ?> parse(byte[] xml) throws IOException {
        try {
            DocumentBuilder builder = factory().newDocumentBuilder();
            builder.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
            // Fails with an exception and prints nothing.
            builder.setErrorHandler(new DefaultHandler());
            var document = builder.parse(new ByteArrayInputStream(xml));
            if (document.getDoctype() != null && document.getDoctype().getInternalSubset() != null) {
                throw new IOException("A property list must not declare anything of its own");
            }
            Element root = document.getDocumentElement();
            List<Element> children = children(root);
            if (!"plist".equals(root.getTagName()) || children.size() != 1
                    || !(value(children.getFirst(), 0) instanceof Map<?, ?> map)) {
                throw new IOException("Not a property list with a dictionary");
            }
            return map;
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("Not a readable property list", e);
        }
    }

    private static DocumentBuilderFactory factory() throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        return factory;
    }

    private static Object value(Element element, int depth) throws IOException {
        if (depth > MAX_DEPTH) {
            throw new IOException("The property list is nested too deeply");
        }
        String text = element.getTextContent();
        return switch (element.getTagName()) {
            case "dict" -> dictionary(element, depth);
            case "array" -> {
                List<Object> list = new ArrayList<>();
                for (Element child : children(element)) {
                    list.add(value(child, depth + 1));
                }
                yield list;
            }
            case "string", "date", "data", "real" -> text;
            case "integer" -> number(text);
            case "true" -> Boolean.TRUE;
            case "false" -> Boolean.FALSE;
            default -> throw new IOException("Unknown element in a property list: " + element.getTagName());
        };
    }

    private static Map<String, Object> dictionary(Element element, int depth) throws IOException {
        List<Element> children = children(element);
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < children.size(); i += 2) {
            if (!"key".equals(children.get(i).getTagName()) || i + 1 >= children.size()) {
                throw new IOException("A dictionary must hold keys and values in turns");
            }
            if (map.put(children.get(i).getTextContent(), value(children.get(i + 1), depth + 1)) != null) {
                throw new IOException("A dictionary has the same key twice");
            }
        }
        return map;
    }

    private static Long number(String text) throws IOException {
        try {
            return Long.valueOf(text.strip());
        } catch (NumberFormatException e) {
            throw new IOException("Not a number: " + text, e);
        }
    }

    private static List<Element> children(Element parent) {
        List<Element> elements = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) {
                elements.add(element);
            }
        }
        return elements;
    }
}
