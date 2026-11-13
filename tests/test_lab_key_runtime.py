"""Encrypted key round trips and the settings save/retry boundary."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_export_runtime import method

ROOT = pathlib.Path(__file__).resolve().parents[1]

CONTEXT = '''package android.content;import java.io.File;public class Context{
 public static final int MODE_PRIVATE=0;final File root;final SharedPreferences prefs=new SharedPreferences();
 public Context(){this(new File("unused"));}public Context(File f){root=f;}
 public File getNoBackupFilesDir(){return new File(root,"no-backup");}
 public SharedPreferences getSharedPreferences(String n,int m){return prefs;}
 public Context getApplicationContext(){return this;}
}'''
PREFS = '''package android.content;public class SharedPreferences{
 public boolean commitOk=true;public final java.util.Map<String,Object> values=new java.util.HashMap<>();
 public boolean getBoolean(String k,boolean d){return (Boolean)values.getOrDefault(k,d);}
 public String getString(String k,String d){return (String)values.getOrDefault(k,d);}
 public Editor edit(){return new Editor();}public class Editor{
 public Editor putBoolean(String k,boolean v){values.put(k,v);return this;}
 public Editor putString(String k,String v){values.put(k,v);return this;}
 public void apply(){}public boolean commit(){return commitOk;}}
}'''
PROVIDER = r'''package mi.tiktokmi;
import java.io.*;import java.security.*;import java.security.cert.Certificate;import java.security.spec.*;
import java.util.*;import javax.crypto.*;
public class TestKeyStore extends Provider {
 static final Map<String,Key> keys=new HashMap<>();static boolean rejectRead;static int generated,readsUntilFailure=-1;
 public TestKeyStore(){super("AndroidKeyStore",1.0,"Test double; AES-GCM uses the real JVM cipher");
  put("KeyStore.AndroidKeyStore",Store.class.getName());put("KeyGenerator.AES",Generator.class.getName());}
 public static class Store extends KeyStoreSpi{
  public Key engineGetKey(String a,char[] p)throws UnrecoverableKeyException{if(rejectRead||readsUntilFailure==0)throw new UnrecoverableKeyException();if(readsUntilFailure>0)readsUntilFailure--;return keys.get(a);}
  public Certificate[] engineGetCertificateChain(String a){return null;}public Certificate engineGetCertificate(String a){return null;}
  public Date engineGetCreationDate(String a){return null;}public void engineSetKeyEntry(String a,Key k,char[] p,Certificate[] c){keys.put(a,k);}
  public void engineSetKeyEntry(String a,byte[] k,Certificate[] c){}public void engineSetCertificateEntry(String a,Certificate c){}
  public void engineDeleteEntry(String a){keys.remove(a);}public Enumeration<String> engineAliases(){return Collections.enumeration(keys.keySet());}
  public boolean engineContainsAlias(String a){return keys.containsKey(a);}public int engineSize(){return keys.size();}
  public boolean engineIsKeyEntry(String a){return keys.containsKey(a);}public boolean engineIsCertificateEntry(String a){return false;}
  public String engineGetCertificateAlias(Certificate c){return null;}public void engineStore(OutputStream o,char[] p){}public void engineLoad(InputStream i,char[] p){}
 }
 public static class Generator extends KeyGeneratorSpi{
  String alias;public void engineInit(SecureRandom r){}public void engineInit(int n,SecureRandom r){}
  public void engineInit(AlgorithmParameterSpec p,SecureRandom r){alias=((android.security.keystore.KeyGenParameterSpec)p).alias;}
  public SecretKey engineGenerateKey(){try{KeyGenerator g=KeyGenerator.getInstance("AES","SunJCE");g.init(256);SecretKey k=g.generateKey();keys.put(alias,k);generated++;return k;}catch(Exception e){throw new AssertionError(e);}}
 }
}'''


@unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
class LabKeyRuntimeTest(unittest.TestCase):
    def run_java(self, sources, entry):
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, source in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(source)
            result = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / p) for p in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stderr)
            result = subprocess.run(["java", "-cp", str(work), entry, str(work / "app")], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_encrypted_round_trip_tampering_and_failed_replacement(self):
        sources = {
            "android/content/Context.java": CONTEXT,
            "android/content/SharedPreferences.java": PREFS,
            "android/security/keystore/KeyProperties.java": '''package android.security.keystore;public class KeyProperties{public static final String KEY_ALGORITHM_AES="AES",BLOCK_MODE_GCM="GCM",ENCRYPTION_PADDING_NONE="NoPadding";public static final int PURPOSE_ENCRYPT=1,PURPOSE_DECRYPT=2;}''',
            "android/security/keystore/KeyGenParameterSpec.java": '''package android.security.keystore;public class KeyGenParameterSpec implements java.security.spec.AlgorithmParameterSpec{
 public String alias;public static class Builder{final String alias;public Builder(String a,int p){alias=a;if(p!=3)throw new AssertionError();}
 public Builder setBlockModes(String... modes){if(!modes[0].equals("GCM"))throw new AssertionError();return this;}
 public Builder setEncryptionPaddings(String... modes){if(!modes[0].equals("NoPadding"))throw new AssertionError();return this;}
 public Builder setRandomizedEncryptionRequired(boolean b){if(!b)throw new AssertionError();return this;}
 public KeyGenParameterSpec build(){KeyGenParameterSpec s=new KeyGenParameterSpec();s.alias=alias;return s;}}}''',
            "mi/tiktokmi/TestKeyStore.java": PROVIDER,
            "mi/tiktokmi/Test.java": r'''package mi.tiktokmi;import java.io.*;import java.nio.file.*;import java.security.*;import java.util.*;
public class Test{
 static void check(boolean v,String message){if(!v)throw new AssertionError(message);}
 public static void main(String[] args)throws Exception{
  Security.addProvider(new TestKeyStore());android.content.Context c=new android.content.Context(new File(args[0]));
  String secret="test-only-private-api-key";LabConfig.saveKey(c,"  "+secret+"  ");
  File file=new File(c.getNoBackupFilesDir(),"mi_lab/key.enc"),temp=new File(file.getParentFile(),"key.enc.tmp");
  byte[] first=Files.readAllBytes(file.toPath());
  check(LabConfig.key(new android.content.Context(new File(args[0]))).equals(secret),"new context reads encrypted key from disk");
  check(!new String(first,java.nio.charset.StandardCharsets.ISO_8859_1).contains(secret)&&c.prefs.values.isEmpty(),"no plaintext preferences or plaintext key file");
  LabConfig.saveKey(c,secret);byte[] second=Files.readAllBytes(file.toPath());
  check(!Arrays.equals(first,second)&&TestKeyStore.generated==1,"fresh IV for each write; existing Keystore key reused");
  TestKeyStore.rejectRead=true;
  try{LabConfig.saveKey(c,"replacement");throw new AssertionError();}catch(LabConfig.KeyStorageException expected){check(!expected.toString().contains(secret),"sanitized Keystore failure");}
  TestKeyStore.rejectRead=false;check(Arrays.equals(second,Files.readAllBytes(file.toPath()))&&LabConfig.key(c).equals(secret),"failed encryption retains old key");
  TestKeyStore.readsUntilFailure=1;
  try{LabConfig.saveKey(c,"replacement");throw new AssertionError();}catch(LabConfig.KeyStorageException expected){check(expected.getMessage().contains("校验失败"),"read-back failure is reported");}
  TestKeyStore.readsUntilFailure=-1;check(LabConfig.key(c).equals(secret)&&!temp.exists(),"failed read-back retains old key and removes staged ciphertext");
  temp.mkdir();Files.writeString(new File(temp,"occupied").toPath(),"block-write");
  try{LabConfig.saveKey(c,"replacement");throw new AssertionError();}catch(LabConfig.KeyStorageException expected){check(expected.getMessage().contains("存储空间"),"file errors are not reported as Keystore failures");}
  check(LabConfig.key(c).equals(secret),"failed disk write retains old key");Files.delete(new File(temp,"occupied").toPath());Files.delete(temp.toPath());
  byte[] damaged=second.clone();damaged[damaged.length-1]^=1;Files.write(file.toPath(),damaged);
  try{LabConfig.key(c);throw new AssertionError("tampering accepted");}catch(LabConfig.KeyStorageException expected){}
  LabConfig.saveKey(c,"replacement");check(LabConfig.key(c).equals("replacement")&&!temp.exists(),"corrupt ciphertext can be replaced securely");
  TestKeyStore.keys.clear();try{LabConfig.key(c);throw new AssertionError();}catch(LabConfig.KeyStorageException expected){}
  LabConfig.saveKey(c,secret);check(LabConfig.key(c).equals(secret),"missing Keystore key can be recreated on explicit save");
  LabConfig.saveKey(c,"");check(!file.exists()&&!temp.exists()&&LabConfig.key(c).isEmpty(),"explicit deletion removes saved ciphertext");
  LabConfig.saveKey(c,secret);LabConfig.Profiles migrated=LabConfig.profiles(c);
  check(migrated.entries.size()==1&&migrated.selectedName().equals("默认 API")&&LabConfig.key(c).equals(secret),"legacy key migrates losslessly into selected default profile");
  File vault=new File(file.getParentFile(),"profiles.enc");check(vault.isFile()&&!file.exists(),"migration retires legacy only after vault is durable");
  String firstId=migrated.active,secondId=LabConfig.saveProfile(c,"","工作 API","arbitrary second key");
  check(LabConfig.profiles(c).entries.size()==2&&LabConfig.key(c).equals(secret),"adding second profile retains current selection");
  check(!new String(Files.readAllBytes(vault.toPath()),java.nio.charset.StandardCharsets.ISO_8859_1).contains("arbitrary second key")&&c.getSharedPreferences("mi_lab",0).values.isEmpty(),"vault and preferences contain no plaintext secrets");
  LabConfig.selectProfile(c,secondId);check(LabConfig.key(c).equals("arbitrary second key"),"explicit switch changes shared credential");
  byte[] beforeDuplicate=Files.readAllBytes(vault.toPath());
  try{LabConfig.saveProfile(c,"","工作 API","duplicate add secret");throw new AssertionError("duplicate name accepted");}catch(LabConfig.KeyStorageException expected){check(expected.getMessage().contains("同名"),"duplicate add reports name conflict");}
  try{LabConfig.saveProfile(c,secondId,"默认 API","duplicate edit secret");throw new AssertionError("duplicate edit name accepted");}catch(LabConfig.KeyStorageException expected){}
  check(Arrays.equals(beforeDuplicate,Files.readAllBytes(vault.toPath()))&&LabConfig.key(c).equals("arbitrary second key")&&LabConfig.profiles(c).entries.size()==2,"duplicate add and edit retain encrypted profiles, current selection, and original key");
  LabConfig.saveProfile(c,secondId,"工作 API","");check(LabConfig.key(c).equals("arbitrary second key"),"same profile can retain its existing name");
  LabConfig.saveProfile(c,secondId,"重命名","");check(LabConfig.key(c).equals("arbitrary second key"),"blank edit preserves existing secret");
  LabConfig.deleteProfile(c,secondId);check(LabConfig.profiles(c).entries.size()==1&&LabConfig.key(c).isEmpty(),"deleting active never silently selects another");
  LabConfig.selectProfile(c,firstId);check(LabConfig.key(c).equals(secret),"remaining profile can be selected explicitly");
  byte[] prior=Files.readAllBytes(vault.toPath());TestKeyStore.readsUntilFailure=2;
  try{LabConfig.saveProfile(c,firstId,"default","new secret");throw new AssertionError();}catch(LabConfig.KeyStorageException expected){}
  TestKeyStore.readsUntilFailure=-1;check(Arrays.equals(prior,Files.readAllBytes(vault.toPath()))&&LabConfig.key(c).equals(secret),"failed vault readback preserves previous profiles");
  byte[] broken=prior.clone();broken[broken.length-1]^=1;Files.write(vault.toPath(),broken);
  try{LabConfig.profiles(c);throw new AssertionError("corrupt vault accepted");}catch(LabConfig.KeyStorageException expected){}
  LabConfig.resetProfiles(c);check(LabConfig.profiles(c).entries.isEmpty()&&LabConfig.key(c).isEmpty(),"explicit reset recovers a corrupt vault without reviving legacy credentials");
  String recovered=LabConfig.saveProfile(c,"","Recovered","recover-key");check(LabConfig.key(c).equals("recover-key"),"new credential can be saved after reset");
  TestKeyStore.keys.clear();try{LabConfig.profiles(c);throw new AssertionError();}catch(LabConfig.KeyStorageException expected){}
  LabConfig.resetProfiles(c);check(LabConfig.profiles(c).entries.isEmpty(),"explicit reset also recovers a missing Keystore key");

 }
}'''.replace("c.prefs.values", 'c.getSharedPreferences("mi_lab",0).values'),
        }
        for name in ("LabConfig", "LabModels"):
            sources[f"mi/tiktokmi/{name}.java"] = (ROOT / f"inject/java/mi/tiktokmi/{name}.java").read_text()
        self.run_java(sources, "mi.tiktokmi.Test")

    def test_visible_save_action_retry_empty_input_and_stale_completion(self):
        source = (ROOT / "inject/java/mi/tiktokmi/LabApiSettings.java").read_text()
        self.assertIn('save.setText("保存 API")', source)
        self.assertIn('secret.setSaveEnabled(false)', source)
        self.assertIn('未测试连接', source)
        activity = '''package mi.tiktokmi;import android.content.*;import android.widget.*;
public class LabApiSettings{
 Context activity=new Context();String owner="one";boolean saving,loaded=true,valid=true;int returned;
 EditText name=new EditText(),secret=new EditText();String originalName="";
 Runnable saved=()->returned++;boolean current(){return valid&&owner.equals(LabPlayback.scope());}
''' + method(source, "private void save(") + r'''
 static void check(boolean v,String message){if(!v)throw new AssertionError(message);}
 public static void main(String[] args){
  LabApiSettings a=new LabApiSettings();TextView status=new TextView();Button save=new Button();
  a.name.setText("我的 API");a.secret.setText("test-secret");LabConfig.failure=true;a.save("",save,status);
  check(!save.isEnabled()&&!a.name.isEnabled()&&!a.secret.isEnabled()&&a.secret.getText().equals("test-secret"),"saving retains masked input and prevents overlapping saves");
  a.save("",save,status);check(Lab.queue.size()==1,"duplicate click does not queue another save");Lab.flush();
  check(a.secret.getText().equals("test-secret")&&save.isEnabled()&&a.name.isEnabled()&&a.returned==0,"failure preserves input and editor for retry");
  LabConfig.failure=false;a.save("",save,status);Lab.flush();
  check(a.secret.getText().isEmpty()&&LabConfig.secret.equals("test-secret")&&a.returned==1&&status.getText().contains("未测试连接"),"successful encrypted save returns list without claiming connection success");
  a.save("existing",save,status);Lab.flush();check(LabConfig.secret.equals("test-secret"),"blank edit preserves existing secret");
  a.save("",save,status);check(Lab.queue.isEmpty()&&status.getText().contains("请填写 API Key"),"empty add does not imply API readiness");
  Lab.accept=false;a.secret.setText("retry");a.save("",save,status);
  check(save.isEnabled()&&a.secret.isEnabled()&&a.secret.getText().equals("retry")&&status.getText().contains("未执行"),"queue rejection restores usable input");Lab.accept=true;
  a.save("",save,status);a.valid=false;Lab.flush();check(a.secret.getText().equals("retry"),"stale completion cannot clear new screen input");
  a.valid=true;a.saving=false;save.setEnabled(true);a.secret.setText("other");a.save("",save,status);LabPlayback.owner="two";Lab.flush();check(LabConfig.secret.equals("retry"),"account change rejects queued mutation");
 }
}'''
        sources = {
            "mi/tiktokmi/LabApiSettings.java": activity,
            "android/content/Context.java": CONTEXT,
            "android/content/SharedPreferences.java": PREFS,
            "android/view/View.java": 'package android.view;public class View{boolean enabled=true;public void setEnabled(boolean v){enabled=v;}public boolean isEnabled(){return enabled;}}',
            "android/widget/TextView.java": 'package android.widget;public class TextView extends android.view.View{String text="";public void setText(String s){text=s;}public String getText(){return text;}}',
            "android/widget/EditText.java": 'package android.widget;public class EditText extends TextView{}',
            "android/widget/Button.java": 'package android.widget;public class Button extends TextView{}',
            "mi/tiktokmi/Lab.java": '''package mi.tiktokmi;class Lab{static boolean accept=true;static java.util.List<Runnable> queue=new java.util.ArrayList<>();static boolean enqueue(Runnable r){if(!accept)return false;queue.add(r);return true;}static void flush(){while(!queue.isEmpty())queue.remove(0).run();}static final Main MAIN=new Main();static class Main{void post(Runnable r){r.run();}}}''',
            "mi/tiktokmi/LabConfig.java": '''package mi.tiktokmi;class LabConfig{static String secret="";static boolean failure;static class KeyStorageException extends IllegalStateException{KeyStorageException(String m){super(m);}}static void saveProfile(android.content.Context c,String id,String name,String value){if(failure)throw new KeyStorageException("save failed");if(!value.isEmpty())secret=value;}}''',
            "mi/tiktokmi/LabUi.java": 'package mi.tiktokmi;class LabUi{static void notice(android.content.Context c,String s){}}',
            "mi/tiktokmi/LabPlayback.java": 'package mi.tiktokmi;class LabPlayback{static String owner="one";static String scope(){return owner;}}',
        }
        self.run_java(sources, "mi.tiktokmi.LabApiSettings")


if __name__ == "__main__":
    unittest.main()
