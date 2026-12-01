package com.douai.module.feature;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
public class ResumeProgressStoreTest {
 @Rule public TemporaryFolder dir=new TemporaryFolder();
 @Test public void accountIsolationClearRejectsQueuedWrites()throws Exception {
  ResumeProgressStore s=new ResumeProgressStore(dir.newFolder()); long epoch=s.epoch("1");
  s.save("1",new ResumeProgressStore.Entry("2",20000,100000,100),epoch,100);
  assertNotNull(s.get("1","2",100));assertNull(s.get("3","2",100));
  s.invalidate("1");s.clearRecords("1");s.save("1",new ResumeProgressStore.Entry("2",20000,100000,100),epoch,100);
  assertNull(s.get("1","2",100));
 }
 @Test public void capacityEvictsOldestEntryWithoutMixingAccounts()throws Exception {
  java.io.File folder=dir.newFolder();
  try(java.io.DataOutputStream out=new java.io.DataOutputStream(new java.io.FileOutputStream(new java.io.File(folder,"1.resume")))) {
   out.writeInt(0x44525031);out.writeInt(2000);
   for(int i=0;i<2000;i++){out.writeUTF(Integer.toString(10000+i));out.writeLong(20000);out.writeLong(100000);out.writeLong(i);}
  }
  ResumeProgressStore s=new ResumeProgressStore(folder);s.save("1",new ResumeProgressStore.Entry("2",20000,100000,3000),0,3000);
  assertNull(s.get("1","10000",3000));assertNotNull(s.get("1","10001",3000));assertNotNull(s.get("1","2",3000));
  try(java.io.DataInputStream in=new java.io.DataInputStream(new java.io.FileInputStream(new java.io.File(folder,"1.resume")))) {in.readInt();assertEquals(2000,in.readInt());}
 }
 @Test public void expiredProgressIsNotReturned()throws Exception {
  ResumeProgressStore s=new ResumeProgressStore(dir.newFolder());s.save("1",new ResumeProgressStore.Entry("2",20000,100000,100),0,100);
  assertNotNull(s.get("1","2",100));assertNull(s.get("1","2",100+30L*86400000));
 }

 @Test public void repeatedPositionAndDurationKeepTheCommittedRecordUntilEitherChanges() throws Exception {
  java.io.File folder=dir.newFolder();
  ResumeProgressStore store=new ResumeProgressStore(folder);
  store.save("1",new ResumeProgressStore.Entry("2",20000,100000,100),0,100);
  java.nio.file.Path file=new java.io.File(folder,"1.resume").toPath();
  java.nio.file.Files.setLastModifiedTime(file,java.nio.file.attribute.FileTime.fromMillis(100000));
  java.nio.file.attribute.FileTime stamp=java.nio.file.Files.getLastModifiedTime(file);
  store.save("1",new ResumeProgressStore.Entry("2",20000,100000,101),0,101);
  assertEquals(stamp,java.nio.file.Files.getLastModifiedTime(file));
  assertEquals(100,store.get("1","2",101).updatedAt);
  store.save("1",new ResumeProgressStore.Entry("2",20000,120000,102),0,102);
  store.save("1",new ResumeProgressStore.Entry("2",15000,120000,103),0,103);
  ResumeProgressStore.Entry result=new ResumeProgressStore(folder).get("1","2",103);
  assertEquals(15000,result.positionMs);
  assertEquals(120000,result.durationMs);
 }

 @Test public void readsShareTheCurrentAccountIndexAndReloadWhenReturningToIt() throws Exception {
  java.io.File folder=dir.newFolder();
  ResumeProgressStore store=new ResumeProgressStore(folder);
  store.save("1",new ResumeProgressStore.Entry("2",20000,100000,100),0,100);
  java.nio.file.Path file=new java.io.File(folder,"1.resume").toPath();
  java.nio.file.Path parked=java.nio.file.Files.move(file,file.resolveSibling("parked"));
  assertEquals(20000,store.get("1","2",101).positionMs);
  assertNull(store.get("3","2",101));
  java.nio.file.Files.move(parked,file);
  new ResumeProgressStore(folder).save("1",new ResumeProgressStore.Entry("2",30000,100000,102),0,102);
  assertEquals(30000,store.get("1","2",103).positionMs);
 }

 @Test public void failedReplacementKeepsLastCommittedPositionAndAllowsRetry() throws Exception {
  java.io.File folder=dir.newFolder();
  ResumeProgressStore store=new ResumeProgressStore(folder);
  store.save("1",new ResumeProgressStore.Entry("2",20000,100000,100),0,100);
  java.nio.file.Path file=new java.io.File(folder,"1.resume").toPath();
  java.nio.file.Path parked=java.nio.file.Files.move(file,file.resolveSibling("parked"));
  java.nio.file.Files.createDirectory(file);
  java.nio.file.Path blocker=java.nio.file.Files.createFile(file.resolve("occupied"));
  ResumeProgressStore.Entry next=new ResumeProgressStore.Entry("2",30000,100000,101);
  assertThrows(java.io.IOException.class,()->store.save("1",next,0,101));
  assertEquals(20000,store.get("1","2",101).positionMs);
  java.nio.file.Files.delete(blocker);
  java.nio.file.Files.delete(file);
  java.nio.file.Files.move(parked,file);
  store.save("1",next,0,102);
  assertEquals(30000,new ResumeProgressStore(folder).get("1","2",102).positionMs);
 }

 @Test public void accountInvalidatedDuringWriteKeepsThePreviousFile() throws Exception {
  java.util.concurrent.atomic.AtomicReference<Runnable> beforeWrite=new java.util.concurrent.atomic.AtomicReference<>();
  java.io.File folder=new java.io.File(dir.newFolder().getPath()){
   @Override public boolean isDirectory(){
    Runnable action=beforeWrite.getAndSet(null);
    if(action!=null)action.run();
    return super.isDirectory();
   }
  };
  ResumeProgressStore store=new ResumeProgressStore(folder);
  store.save("1",new ResumeProgressStore.Entry("2",20000,100000,100),0,100);
  beforeWrite.set(()->store.invalidate("1"));
  store.save("1",new ResumeProgressStore.Entry("2",30000,100000,101),0,101);
  assertEquals(20000,new ResumeProgressStore(folder).get("1","2",102).positionMs);
 }

 @Test public void revisitingTheSamePositionRenewsItsRetentionOnce() throws Exception {
  java.io.File folder=dir.newFolder();
  ResumeProgressStore store=new ResumeProgressStore(folder);
  long revisit=ResumeProgressStore.RETENTION-1000;
  store.save("1",new ResumeProgressStore.Entry("2",20000,100000,100,1),0,100);
  store.save("1",new ResumeProgressStore.Entry("2",20000,100000,revisit,2),0,revisit);
  store.save("1",new ResumeProgressStore.Entry("2",20000,100000,revisit+500,2),0,revisit+500);
  ResumeProgressStore.Entry remaining=new ResumeProgressStore(folder).get("1","2",ResumeProgressStore.RETENTION+101);
  assertNotNull(remaining);
  assertEquals(revisit,remaining.updatedAt);
 }
}
