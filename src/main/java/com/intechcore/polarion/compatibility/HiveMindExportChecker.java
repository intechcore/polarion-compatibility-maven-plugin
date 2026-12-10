package com.intechcore.polarion.compatibility;

import org.jetbrains.annotations.NotNull;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

/**
 * Finds the classes which Polarion resolves by scanning all bundles, in a package the bundle exports.
 *
 * <p>Polarion resolves a class named in a {@code <contribution>} of {@code hivemodule.xml} with
 * {@code HiveMindXmlParser.resolveClass}. It first looks for a bundle whose symbolic name is a
 * prefix of the package. When none matches, {@code findBundleByScanningAll} asks every bundle to
 * load the class and takes the first that succeeds. {@code org.glassfish.jaxb.runtime} declares
 * {@code DynamicImport-Package: *}, so it loads any class from any exported package. When it comes
 * first, it wires itself to the package of the extension. A refresh of the extension then reaches
 * the platform bundles, and the extension cannot be redeployed without a restart.</p>
 *
 * <p>A package which is not exported is safe: the dynamic import fails, and the scan goes on to the
 * bundle of the extension. A class in a {@code <service-point>} is safe too, because HiveMind loads
 * it with the class loader of its own module.</p>
 */
public final class HiveMindExportChecker {

    /**
     * The path of the HiveMind descriptor inside a bundle.
     */
    public static final String DESCRIPTOR = "META-INF/hivemodule.xml";

    private static final Pattern CLASS_NAME = Pattern.compile("[a-z_][\\w.]*\\.[A-Z][\\w$]*");

    private HiveMindExportChecker() {
    }

    /**
     * Returns a finding for every contributed class in an exported package outside the symbolic name.
     *
     * @param manifest   the raw manifest of the bundle
     * @param descriptor the raw {@code hivemodule.xml} of the bundle
     * @param container  the jar holding both
     * @return the findings, empty when no contributed class is at risk
     * @throws IOException when the manifest or the descriptor cannot be parsed
     */
    public static @NotNull List<Violation> check(byte[] manifest, byte[] descriptor, @NotNull String container) throws IOException {
        Attributes attributes = new Manifest(new ByteArrayInputStream(manifest)).getMainAttributes();
        String symbolicName = firstClause(attributes.getValue("Bundle-SymbolicName"));
        Set<String> exported = exportedPackages(attributes.getValue("Export-Package"));
        List<Violation> violations = new ArrayList<>();
        if (symbolicName.isEmpty() || exported.isEmpty()) {
            return violations;
        }
        for (String className : contributedClasses(descriptor)) {
            String packageName = className.substring(0, className.lastIndexOf('.'));
            if (exported.contains(packageName) && !isUnder(packageName, symbolicName)) {
                violations.add(new Violation(Violation.Kind.HIVEMIND_EXPORT, packageName, null, container, DESCRIPTOR, className));
            }
        }
        return violations;
    }

    /**
     * Returns the class names held by attribute values inside the {@code <contribution>} elements, in document order.
     *
     * <p>A value counts when it is a class name as a whole, optionally behind a prefix such as {@code instance:}.
     * The attributes of {@code <contribution>} itself name the configuration point, not a class.</p>
     */
    static @NotNull Set<String> contributedClasses(byte[] descriptor) throws IOException {
        Set<String> classes = new LinkedHashSet<>();
        NodeList contributions = parse(descriptor).getElementsByTagName("contribution");
        for (int i = 0; i < contributions.getLength(); i++) {
            NodeList descendants = ((Element) contributions.item(i)).getElementsByTagName("*");
            for (int j = 0; j < descendants.getLength(); j++) {
                addClasses((Element) descendants.item(j), classes);
            }
        }
        return classes;
    }

    private static void addClasses(@NotNull Element element, @NotNull Set<String> classes) {
        NamedNodeMap attributes = element.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            String value = attributes.item(i).getNodeValue().trim();
            String candidate = value.substring(value.lastIndexOf(':') + 1);
            if (CLASS_NAME.matcher(candidate).matches()) {
                classes.add(candidate);
            }
        }
    }

    private static @NotNull Document parse(byte[] descriptor) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(descriptor));
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("Cannot parse " + DESCRIPTOR + ": " + e.getMessage(), e);
        }
    }

    /**
     * Returns the package names of an {@code Export-Package} header.
     *
     * <p>A clause may name several packages before its attributes, as in {@code a;b;version=1}, and
     * a quoted attribute value may hold commas, as in {@code uses:="a,b"}.</p>
     */
    static @NotNull Set<String> exportedPackages(String header) {
        Set<String> packages = new LinkedHashSet<>();
        if (header == null) {
            return packages;
        }
        for (String clause : split(header, ',')) {
            for (String part : split(clause, ';')) {
                String name = part.trim();
                if (!name.isEmpty() && name.indexOf('=') < 0) {
                    packages.add(name);
                }
            }
        }
        return packages;
    }

    private static @NotNull String firstClause(String header) {
        return header == null ? "" : split(header, ';').getFirst().trim();
    }

    /**
     * Mirrors {@code findBundleByPackagePrefix}: a symbolic name equal to the package or to one of its parents wins.
     */
    private static boolean isUnder(@NotNull String packageName, @NotNull String symbolicName) {
        return packageName.equals(symbolicName) || packageName.startsWith(symbolicName + ".");
    }

    private static @NotNull List<String> split(@NotNull String value, char separator) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        boolean escaped = false;
        for (char c : value.toCharArray()) {
            if (escaped) {
                escaped = false;
            } else if (quoted && c == '\\') {
                escaped = true;
            } else if (c == '"') {
                quoted = !quoted;
            }
            if (c == separator && !quoted) {
                parts.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        parts.add(current.toString());
        return parts;
    }
}
