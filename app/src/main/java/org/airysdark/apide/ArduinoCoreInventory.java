package org.airysdark.apide;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Durable inventory for structurally validated Arduino cores. Records metadata only; it does not install or activate tools. */
public final class ArduinoCoreInventory {
    private static final String FORMAT = "1";
    private final File root, registry;

    public static final class Entry {
        public final String packageId, version, architecture, directory, archiveSha256;
        public final List<String> boardIds;
        public final boolean enabled;
        private Entry(String p, String v, String a, List<String> b, String d, String h, boolean e) {
            packageId=p; version=v; architecture=a; boardIds=Collections.unmodifiableList(new ArrayList<>(b));
            directory=d; archiveSha256=h; enabled=e;
        }
        public String key() { return packageId + "@" + version; }
    }

    public ArduinoCoreInventory(File coreRoot, File inventoryFile) {
        if (coreRoot == null || inventoryFile == null) throw new IllegalArgumentException("Core root and inventory file are required.");
        root=coreRoot; registry=inventoryFile;
    }

    public synchronized List<Entry> list() throws IOException {
        Properties p=read(); int n;
        try { n=Integer.parseInt(p.getProperty("count","0")); } catch(NumberFormatException e) { throw new IOException("Invalid core inventory count.",e); }
        if(n<0 || n>2000) throw new IOException("Core inventory count exceeds limit.");
        List<Entry> out=new ArrayList<>(); Set<String> seenKeys=new HashSet<>();
        for(int i=0;i<n;i++) {
            String k="e."+i+".";
            String id=dec(req(p,k+"id")), ver=dec(req(p,k+"version")), arch=dec(req(p,k+"arch"));
            String dir=dec(req(p,k+"dir")), hash=req(p,k+"sha").toLowerCase(Locale.ROOT), en=req(p,k+"enabled");
            if(!en.equals("true")&&!en.equals("false")) throw new IOException("Invalid enabled flag.");
            identity(id,ver,arch);
            if(!seenKeys.add(id+"@"+ver)) throw new IOException("Duplicate core package/version in inventory.");
            if(!hash.matches("[0-9a-f]{64}")) throw new IOException("Invalid core archive SHA-256.");
            String encodedBoards=p.getProperty(k+"boards"); if(encodedBoards==null) throw new IOException("Missing core inventory field "+k+"boards"); List<String> boards=decodeBoards(encodedBoards);
            File f=inside(dir);
            if(!f.isDirectory() || !new File(f,"platform.txt").isFile() || Files.isSymbolicLink(new File(f,"platform.txt").toPath()))
                throw new IOException("Inventoried core is missing a regular platform.txt: "+id+"@"+ver);
            out.add(new Entry(id,ver,arch,boards,f.getCanonicalPath(),hash,Boolean.parseBoolean(en)));
        }
        return Collections.unmodifiableList(out);
    }

    public synchronized void registerValidated(String id,String version,String architecture,List<String> boards,File directory,String sha256) throws IOException {
        identity(id,version,architecture);
        if(boards==null || boards.size()>500) throw new IOException("Invalid board list.");
        List<String> clean=new ArrayList<>();
        for(String b:boards) { if(b==null||!b.matches("[A-Za-z0-9._:-]{1,160}")) throw new IOException("Invalid board ID."); if(clean.contains(b)) throw new IOException("Duplicate board ID."); clean.add(b); }
        if(sha256==null||!sha256.matches("(?i)[0-9a-f]{64}")) throw new IOException("A valid archive SHA-256 is required.");
        File f=inside(directory==null?null:directory.getPath());
        if(!f.isDirectory()||!new File(f,"platform.txt").isFile()||Files.isSymbolicLink(new File(f,"platform.txt").toPath()))
            throw new IOException("Core directory must contain a regular platform.txt.");
        List<Entry> entries=new ArrayList<>(list());
        for(Entry e:entries) if(e.packageId.equals(id)&&e.version.equals(version)) throw new IOException("Core version already inventoried.");
        entries.add(new Entry(id,version,architecture,clean,f.getCanonicalPath(),sha256.toLowerCase(Locale.ROOT),true)); write(entries);
    }

    public synchronized void setEnabled(String id,String version,boolean enabled) throws IOException {
        List<Entry> es=new ArrayList<>(list()); boolean found=false;
        for(int i=0;i<es.size();i++){Entry e=es.get(i);if(e.packageId.equals(id)&&e.version.equals(version)){es.set(i,new Entry(e.packageId,e.version,e.architecture,e.boardIds,e.directory,e.archiveSha256,enabled));found=true;}}
        if(!found)throw new IOException("Core version not inventoried."); write(es);
    }
    /** Removes metadata only; callers must separately perform safe filesystem removal. */
    public synchronized void forget(String id,String version) throws IOException {
        List<Entry> es=new ArrayList<>(list()); if(!es.removeIf(e->e.packageId.equals(id)&&e.version.equals(version)))throw new IOException("Core version not inventoried."); write(es);
    }

    private Properties read() throws IOException {
        Properties p=new Properties(); if(!registry.exists())return p;
        if(!registry.isFile()||Files.isSymbolicLink(registry.toPath())||registry.length()>2L*1024*1024)throw new IOException("Invalid core inventory file.");
        try(FileInputStream in=new FileInputStream(registry)){p.load(in);}
        if(!FORMAT.equals(p.getProperty("formatVersion")))throw new IOException("Unsupported core inventory format."); return p;
    }
    private void write(List<Entry> es) throws IOException {
        if(es.size()>2000)throw new IOException("Core inventory entry limit exceeded.");
        es.sort(Comparator.comparing(Entry::key,String.CASE_INSENSITIVE_ORDER)); Properties p=new Properties();
        p.setProperty("formatVersion",FORMAT);p.setProperty("count",Integer.toString(es.size()));
        for(int i=0;i<es.size();i++){Entry e=es.get(i);String k="e."+i+".";
            p.setProperty(k+"id",enc(e.packageId));p.setProperty(k+"version",enc(e.version));p.setProperty(k+"arch",enc(e.architecture));
            p.setProperty(k+"dir",enc(e.directory));p.setProperty(k+"sha",e.archiveSha256);p.setProperty(k+"enabled",Boolean.toString(e.enabled));p.setProperty(k+"boards",encodeBoards(e.boardIds));
        }
        File parent=registry.getAbsoluteFile().getParentFile();if(parent==null||(!parent.isDirectory()&&!parent.mkdirs()))throw new IOException("Cannot create inventory directory.");
        File tmp=File.createTempFile("apide-cores-",".tmp",parent);boolean moved=false;
        try{try(FileOutputStream out=new FileOutputStream(tmp)){p.store(out,"AP-IDE core inventory");out.getFD().sync();}
            try{Files.move(tmp.toPath(),registry.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(tmp.toPath(),registry.toPath(),StandardCopyOption.REPLACE_EXISTING);}moved=true;
        }finally{if(!moved)Files.deleteIfExists(tmp.toPath());}
    }
    private File inside(String path) throws IOException {
        if(path==null||path.trim().isEmpty())throw new IOException("Core directory required.");
        if(!root.exists()&&!root.mkdirs())throw new IOException("Cannot create core root.");
        Path rootPath=root.getAbsoluteFile().toPath().normalize();
        if(Files.isSymbolicLink(rootPath))throw new IOException("Core root cannot be a symbolic link.");
        Path supplied=new File(path).getAbsoluteFile().toPath().normalize();
        // Check the lexical path before canonicalization: canonical paths erase evidence of symlinks.
        if(!supplied.startsWith(rootPath)||supplied.equals(rootPath))
            throw new IOException("Core directory must be inside the private core root.");
        Path cursor=rootPath;
        Path relative=rootPath.relativize(supplied);
        for(Path segment:relative) {
            cursor=cursor.resolve(segment);
            if(Files.exists(cursor, java.nio.file.LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(cursor))
                throw new IOException("Core path contains a symbolic link.");
        }
        File canonicalRoot=root.getCanonicalFile(), canonicalCandidate=supplied.toFile().getCanonicalFile();
        if(canonicalCandidate.equals(canonicalRoot)
                || !canonicalCandidate.getPath().startsWith(canonicalRoot.getPath()+File.separator))
            throw new IOException("Resolved core directory is outside the private core root.");
        return canonicalCandidate;
    }
    private static void identity(String id,String v,String a)throws IOException{
        if(id==null||!id.matches("[A-Za-z0-9._:-]{1,128}")||v==null||!v.matches("[A-Za-z0-9.+_-]{1,80}")||a==null||!a.matches("[A-Za-z0-9._-]{1,80}"))throw new IOException("Invalid core package ID, version, or architecture.");
    }
    private static String req(Properties p,String k)throws IOException{String v=p.getProperty(k);if(v==null||v.isEmpty())throw new IOException("Missing core inventory field "+k);return v;}
    private static String enc(String s){return Base64.getEncoder().encodeToString(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
    private static String dec(String s)throws IOException{try{return new String(Base64.getDecoder().decode(s),java.nio.charset.StandardCharsets.UTF_8);}catch(IllegalArgumentException e){throw new IOException("Invalid encoded core inventory field.",e);}}
    private static String encodeBoards(List<String> b){List<String> out=new ArrayList<>();for(String s:b)out.add(enc(s));return String.join(",",out);}
    private static List<String> decodeBoards(String s)throws IOException{
        List<String> out=new ArrayList<>();
        if(!s.isEmpty()) for(String part:s.split(",",-1)) {
            String board=dec(part);
            if(!board.matches("[A-Za-z0-9._:-]{1,160}")) throw new IOException("Invalid board ID in core inventory.");
            if(out.contains(board)) throw new IOException("Duplicate board ID in core inventory.");
            out.add(board);
        }
        if(out.size()>500)throw new IOException("Core board list exceeds limit.");
        return out;
    }
}
