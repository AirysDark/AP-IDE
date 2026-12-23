package org.airysdark.apide;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Builds dependency-first install plans from catalogue metadata; never installs or downloads archives. */
public final class ArduinoLibraryDependencyResolver {
    public static final int MAX_PLAN_SIZE = 256;

    public static final class ResolutionException extends Exception {
        public ResolutionException(String message) { super(message); }
    }
    public static final class Plan {
        public final List<ArduinoLibraryCatalog.LibraryVersion> installOrder;
        private Plan(List<ArduinoLibraryCatalog.LibraryVersion> order) {
            installOrder = Collections.unmodifiableList(new ArrayList<>(order));
        }
    }
    private ArduinoLibraryDependencyResolver() { }

    public static Plan resolve(List<ArduinoLibraryCatalog.LibraryVersion> catalogue,
            ArduinoLibraryCatalog.LibraryVersion requested) throws ResolutionException {
        if (catalogue == null || catalogue.isEmpty()) throw new ResolutionException("Library catalogue is empty.");
        if (requested == null) throw new ResolutionException("A requested library version is required.");
        Map<String, ArduinoLibraryCatalog.LibraryVersion> chosen = new LinkedHashMap<>();
        List<ArduinoLibraryCatalog.LibraryVersion> order = new ArrayList<>();
        visit(catalogue, requested, chosen, order);
        return new Plan(order);
    }

    private static void visit(List<ArduinoLibraryCatalog.LibraryVersion> catalogue,
            ArduinoLibraryCatalog.LibraryVersion candidate,
            Map<String, ArduinoLibraryCatalog.LibraryVersion> chosen,
            List<ArduinoLibraryCatalog.LibraryVersion> order) throws ResolutionException {
        if (candidate.name == null || candidate.name.trim().isEmpty()
                || candidate.version == null || candidate.version.trim().isEmpty())
            throw new ResolutionException("A library candidate has no name or version.");
        if (!candidate.hasVerifiedArchiveMetadata())
            throw new ResolutionException("Archive metadata is incomplete or unsafe for " + candidate.name + "@" + candidate.version + ".");
        ArduinoLibraryCatalog.LibraryVersion existing = chosen.get(candidate.name);
        if (existing != null) {
            if (!existing.version.equals(candidate.version))
                throw new ResolutionException("Conflicting versions required for " + candidate.name + ": "
                        + existing.version + " and " + candidate.version + ".");
            return;
        }
        if (chosen.size() >= MAX_PLAN_SIZE)
            throw new ResolutionException("Dependency plan exceeds the " + MAX_PLAN_SIZE + " library safety limit.");
        chosen.put(candidate.name, candidate);
        for (ArduinoLibraryCatalog.Dependency dependency : candidate.dependencies) {
            ArduinoLibraryCatalog.LibraryVersion selected = select(catalogue, dependency);
            visit(catalogue, selected, chosen, order);
        }
        order.add(candidate);
    }

    private static ArduinoLibraryCatalog.LibraryVersion select(
            List<ArduinoLibraryCatalog.LibraryVersion> catalogue,
            ArduinoLibraryCatalog.Dependency dependency) throws ResolutionException {
        ArduinoLibraryCatalog.LibraryVersion best = null;
        for (ArduinoLibraryCatalog.LibraryVersion candidate : catalogue) {
            if (!candidate.name.equals(dependency.name)) continue;
            if (!dependency.version.isEmpty() && !candidate.version.equals(dependency.version)) continue;
            if (best == null || compareVersions(candidate.version, best.version) > 0) best = candidate;
        }
        if (best == null) throw new ResolutionException("No catalogue version satisfies dependency "
                + dependency.name + (dependency.version.isEmpty() ? "" : "@" + dependency.version) + ".");
        return best;
    }

    static int compareVersions(String left, String right) {
        String[] a = left.split("[.-]");
        String[] b = right.split("[.-]");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            String x = i < a.length ? a[i] : "0";
            String y = i < b.length ? b[i] : "0";
            int result;
            if (x.matches("\\d+") && y.matches("\\d+")) {
                try { result = Long.compare(Long.parseLong(x), Long.parseLong(y)); }
                catch (NumberFormatException tooLarge) {
                    result = x.length() == y.length() ? x.compareTo(y) : Integer.compare(x.length(), y.length());
                }
            } else result = x.compareToIgnoreCase(y);
            if (result != 0) return result;
        }
        return 0;
    }
}
