package com.github.polymertim.emcshopscribe.core;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Item catalog for name resolution. Preferred source: a locally installed EMC
 * Shopkeeper's items.xml — read at runtime, NEVER bundled (DECISIONS D-06).
 * The loader extracts only what resolution needs: display name + emcNames
 * aliases (time-bound "[...]" prefixes stripped; resolution has no timestamp
 * to window on, and display names are what signs abbreviate anyway).
 */
public final class Catalog {

	private final List<CatalogItem> items;
	private final Map<String, CatalogItem> byNormalizedName = new HashMap<>();

	public Catalog(List<CatalogItem> items) {
		this.items = List.copyOf(items);
		for (CatalogItem item : this.items) {
			byNormalizedName.put(normalize(item.name()), item);
		}
		for (CatalogItem item : this.items) {
			for (String alias : item.aliases()) {
				byNormalizedName.putIfAbsent(normalize(alias), item);
			}
		}
	}

	public static String normalize(String s) {
		return s.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
	}

	public Optional<CatalogItem> exact(String text) {
		return Optional.ofNullable(byNormalizedName.get(normalize(text)));
	}

	public List<CatalogItem> items() {
		return items;
	}

	public int size() {
		return items.size();
	}

	/**
	 * {@return the catalog held in an {@code items.xml}}
	 *
	 * <p>The parser is locked down before it reads anything: no DTD, no entity expansion, no
	 * XInclude. Today the file is EMC Shopkeeper's own and the path is the owner's own setting, so
	 * this changes nothing — but the path <i>is</i> a setting, this mod is meant to be given to other
	 * people, and an XML reader that follows DOCTYPE declarations is a reader that can be pointed at
	 * the rest of the filesystem. Three lines to not have that property.
	 */
	public static Catalog loadItemsXml(Path file) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		factory.setExpandEntityReferences(false);
		factory.setXIncludeAware(false);

		Document doc = factory.newDocumentBuilder().parse(file.toFile());
		NodeList nodes = doc.getElementsByTagName("Item");
		List<CatalogItem> list = new ArrayList<>();
		for (int i = 0; i < nodes.getLength(); i++) {
			Element e = (Element) nodes.item(i);
			String name = e.getAttribute("name");
			if (name.isBlank()) {
				continue;
			}
			List<String> aliases = new ArrayList<>();
			String emcNames = e.getAttribute("emcNames");
			if (!emcNames.isBlank()) {
				for (String raw : emcNames.split(",")) {
					String alias = raw.trim().replaceFirst("^\\[[^\\]]*\\]", "").trim();
					if (!alias.isEmpty()) {
						aliases.add(alias);
					}
				}
			}
			list.add(new CatalogItem(name, List.copyOf(aliases)));
		}
		return new Catalog(list);
	}
}
