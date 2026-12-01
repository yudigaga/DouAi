package com.douai.module.feature;
import java.io.*;
import java.nio.file.*;
import java.util.*;
/** Independent account V1 file, used only on the playback serial IO executor. */
final class ResumeProgressStore {
 static final long RETENTION=30L*86400000;
 static final class Entry {
  final String aid;
  final long positionMs,durationMs,updatedAt,visit;
  Entry(String a,long p,long d,long t){this(a,p,d,t,0);}
  Entry(String a,long p,long d,long t,long visit){
   aid=a;positionMs=p;durationMs=d;updatedAt=t;this.visit=visit;
  }
 }
 private final File directory;private final Map<String,Long> epochs=new java.util.concurrent.ConcurrentHashMap<>();
 private final Object commitLock=new Object();
 private String loadedAccount;
 private long loadedEpoch;
 private Map<String,Entry> index;
 ResumeProgressStore(File f){directory=f;}
 long epoch(String a){return epochs.getOrDefault(a,0L);}
 void invalidate(String account){
  synchronized(commitLock){epochs.merge(account,1L,Long::sum);}
 }
 private File file(String a){if(!PlaybackBookmarkStore.id(a))throw new IllegalArgumentException("account");return new File(directory,a+".resume");}
 private Map<String,Entry> read(String a)throws IOException {
  File f=file(a);Map<String,Entry> rows=new LinkedHashMap<>();if(!f.exists())return rows;
  if(f.length()>512000)throw new IOException("resume size");
  try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(f)))){
   if(in.readInt()!=0x44525031)throw new IOException("resume version");int n=in.readInt();if(n<0||n>2000)throw new IOException("resume count");
   for(int i=0;i<n;i++){Entry e=new Entry(in.readUTF(),in.readLong(),in.readLong(),in.readLong());
    if(!PlaybackBookmarkStore.id(e.aid)||e.positionMs<0||e.durationMs<=0||e.positionMs>e.durationMs)throw new IOException("resume entry");
    rows.putIfAbsent(e.aid,e);
   }if(in.read()!=-1)throw new IOException("resume tail");
  }return rows;
 }
 private Map<String,Entry> index(String account)throws IOException {
  long generation=epoch(account);
  if(!account.equals(loadedAccount)||loadedEpoch!=generation){
   index=read(account);
   loadedAccount=account;
   loadedEpoch=generation;
  }
  return index;
 }
 private static boolean retained(Entry entry,long now){
  return entry!=null && entry.updatedAt<=now && now-entry.updatedAt<RETENTION;
 }
 synchronized Entry get(String account,String id,long now)throws IOException {
  Entry entry=index(account).get(id);
  return retained(entry,now)?entry:null;
 }
 synchronized void save(String a,Entry e,long epoch,long now)throws IOException {
  if(epoch!=epoch(a))return;if(!PlaybackBookmarkStore.id(e.aid)||e.positionMs<0||e.durationMs<=0||e.positionMs>e.durationMs)return;
  Map<String,Entry> current=index(a);
  Entry previous=current.get(e.aid);
  if(retained(previous,now)&&previous.visit==e.visit
          && previous.positionMs==e.positionMs && previous.durationMs==e.durationMs)return;
  List<Entry> rows=new ArrayList<>(current.size()+1);
  for(Entry other:current.values())if(!other.aid.equals(e.aid)&&retained(other,now))rows.add(other);
  rows.add(e);
  rows.sort(Comparator.comparingLong((Entry row)->row.updatedAt).reversed());
  if(rows.size()>2000)rows.remove(rows.size()-1);
  if(!write(a,rows,epoch))return;
  current.clear();
  for(Entry row:rows)current.put(row.aid,row);
 }
 synchronized void clearRecords(String account)throws IOException {
  write(account,Collections.emptyList(),null);
  if(account.equals(loadedAccount))index.clear();
 }
 private boolean write(String a,List<Entry> rows,Long expectedEpoch)throws IOException {
  File target=file(a);if(!directory.isDirectory()&&!directory.mkdirs()&&!directory.isDirectory())throw new IOException("directory");
  File tmp=File.createTempFile("resume-",".tmp",directory);
  try{try(FileOutputStream f=new FileOutputStream(tmp);DataOutputStream out=new DataOutputStream(new BufferedOutputStream(f))){
   out.writeInt(0x44525031);out.writeInt(rows.size());for(Entry e:rows){out.writeUTF(e.aid);out.writeLong(e.positionMs);out.writeLong(e.durationMs);out.writeLong(e.updatedAt);}out.flush();f.getFD().sync();}
   Path source=tmp.toPath(),destination=target.toPath();
   // Serialize publication with invalidation without holding the lock during fsync.
   synchronized(commitLock){
    if(expectedEpoch!=null&&expectedEpoch!=epoch(a))return false;
    Files.move(source,destination,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
   }
   return true;
  }finally{Files.deleteIfExists(tmp.toPath());}
 }
}
