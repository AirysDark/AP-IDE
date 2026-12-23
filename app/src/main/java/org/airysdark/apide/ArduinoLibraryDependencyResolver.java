package org.airysdark.apide;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Set;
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
        visit(catalogue, requested, chosen, new HashSet<>(), order);
        return new Plan(order);
    }

    private static void visit(List<ArduinoLibraryCatalog.LibraryVersion> catalogue,
            ArduinoLibraryCatalog.LibraryVersion candidate,
            Map<String, ArduinoLibraryCatalog.LibraryVersion> chosen,
            Set<String> visiting, List<ArduinoLibraryCatalog.LibraryVersion> order) throws ResolutionException {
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
            if (visiting.contains(candidate.name)) {
                throw new ResolutionException("Circular library dependency detected at " + candidate.name + ".");
            }
            return;
        }
        if (chosen.size() >= MAX_PLAN_SIZE)
            throw new ResolutionException("Dependency plan exceeds the " + MAX_PLAN_SIZE + " library safety limit.");
        chosen.put(candidate.name, candidate);
        visiting.add(candidate.name);
        for (ArduinoLibraryCatalog.Dependency dependency : candidate.dependencies) {
            ArduinoLibraryCatalog.LibraryVersion selected = select(catalogue, dependency);
            visit(catalogue, selected, chosen, visiting, order);
        }
        order.add(candidate);
        visiting.remove(candidate.name);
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

    /** Numeric dotted versions are compared by component; prereleases sort before releases. */
    static int compareVersions(String left, String right) {
        String aValue = left.split("\\+", 2)[0];
        String bValue = right.split("\\+", 2)[0];
        String[] aParts = aValue.split("-", 2);
        String[] bParts = bValue.split("-", 2);
        String[] a = aParts[0].split("\\.");
        String[] b = bParts[0].split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            String x = i < a.length ? a[i] : "0";
            String y = i < b.length ? b[i] : "0";
            int result = compareVersionPart(x, y);
            if (result != 0) return result;
        }
        boolean aPre = aParts.length > 1 && !aParts[1].isEmpty();
        boolean bPre = bParts.length > 1 && !bParts[1].isEmpty();
        if (aPre != bPre) return aPre ? -1 : 1;
        if (!aPre) return 0;
        String[] ap = aParts[1].split("[.-]");
        String[] bp = bParts[1].split("[.-]");
        for (int i = 0; i < Math.max(ap.length, bp.length); i++) {
            if (i >= ap.length) return -1;
            if (i >= bp.length) return 1;
            int result = compareVersionPart(ap[i], bp[i]);
            if (result != 0) return result;
        }
        return 0;
    }

    private static int compareVersionPart(String x, String y) {
        if (x.matches("\\d+") && y.matches("\\d+")) {
            try { return Long.compare(Long.parseLong(x), Long.parseLong(y)); }
            catch (NumberFormatException tooLarge) {
                return x.length() == y.length() ? x.compareTo(y) : Integer.compare(x.length(), y.length());
            }
        }
        if (x.matches("\\d+")) return -1;
        if (y.matches("\\d+")) return 1;
        return x.compareToIgnoreCase(y);
    }
}
