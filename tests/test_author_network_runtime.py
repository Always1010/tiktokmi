"""Retired author services never open a connection, even through redirects."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from network_doubles import with_network


def run_java(test, sources, main='mi.tiktokmi.Test'):
    with tempfile.TemporaryDirectory() as directory:
        work = pathlib.Path(directory)
        for name, content in sources.items():
            path = work / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content)
        built = subprocess.run(['javac', '-encoding', 'UTF-8', '-d', directory] +
                               [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
        test.assertEqual(0, built.returncode, built.stderr)
        result = subprocess.run(['java', '-cp', directory, main, directory],
                                capture_output=True, text=True, timeout=30)
        test.assertEqual(0, result.returncode, result.stdout + result.stderr)


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
class AuthorNetworkRuntimeTest(unittest.TestCase):
    def test_requests_redirects_and_native_downloads(self):
        sources = with_network({})
        sources['mi/tiktokmi/Test.java'] = r'''package mi.tiktokmi;
import java.io.*;import java.net.*;import java.util.*;
public class Test {
 static int opens;static final List<String> addresses=new ArrayList<>();
 static void check(boolean okay,String why){if(!okay)throw new AssertionError(why);}
 static class Connection extends HttpURLConnection {
  Connection(URL u){super(u);}
  public void connect(){}public void disconnect(){}public boolean usingProxy(){return false;}
  public int getResponseCode(){check(!getInstanceFollowRedirects(),"implicit redirect enabled");return url.getPath().equals("/redirect")?302:200;}
  public String getHeaderField(String name){return "Location".equals(name)?"https://fuckramochka.github.io/tiktokmi/api/claim":null;}
  public int getContentLength(){return 3;}
  public InputStream getInputStream(){return new ByteArrayInputStream(new byte[]{1,2,3});}
  public OutputStream getOutputStream(){return new ByteArrayOutputStream();}
 }
 public static void main(String[] args)throws Exception {
  URL.setURLStreamHandlerFactory(protocol->new URLStreamHandler(){protected URLConnection openConnection(URL u){
   opens++;addresses.add(u.toString());return new Connection(u);
  }});
  String[] denied={"https://fuckramochka.github.io/tiktokmi/api/claim",
   "https://FUCKRAMOCHKA.GITHUB.IO./tiktokmi/api/crash", "https://sub.fuckramochka.github.io/anything",
   "https://raw.githubusercontent.com/fuckramochka/tiktokmi/main/version.json",
   "https://raw.githubusercontent.com/other/%2e%2e/fuckramochka/tiktokmi/main/version.json",
   "https://github.com/fuckramochka/tiktokmi/releases/download/test.apk",
   "https://api.github.com/repos/fuckramochka/tiktokmi/releases/latest"};
  File target=new File(args[0],"download");
  for(String address:denied){
   check(!Net.allowed(address),"retired address allowed");
   check(Net.fetch(address,null)==null,"fetch");check(Net.bytes(address)==null,"bytes");check(Net.text(address)==null,"text");
   check(Net.post(address,"{\"uid\":\"123\"}")==null,"post");check(Net.postResult(address,"{}")==null,"postResult");
   check(!Net.talk(address,"{}").ok(),"talk");check(!Net.deliver(address,"text/plain",new byte[]{1}).ok(),"deliver");
   check(Net.send(address,"text/plain",new byte[]{1})==null,"send");check(!Net.download(address,target,null),"download");
  }
  check(opens==0,"a retired request opened a connection");
  check(Net.allowed("https://api.openai.com/v1/responses"),"explicit AI client still allowed");
  check(Net.bytes("https://v16.tiktokcdn.com/media").length==3,"native media download");
  check(Net.download("https://v16.tiktokcdn.com/video",target,null)&&target.length()==3,"native file download");
  int before=opens;
  check(!Net.download("https://v16.tiktokcdn.com/redirect",new File(args[0],"redirected"),null),"blocked redirect accepted");
  check(opens==before+1,"redirect contacted a retired service");
  check(Net.talk("https://v16.tiktokcdn.com/redirect","{}").code==302,"POST redirect followed");
  check(Net.deliver("https://v16.tiktokcdn.com/redirect","text/plain",new byte[]{1}).code==302,"raw POST redirect followed");
  for(String address:addresses)check(Net.allowed(address),"retired service contacted");
 }
}'''
        run_java(self, sources)

    def test_legacy_entry_points_finish_without_account_access_or_network(self):
        root = pathlib.Path(__file__).resolve().parents[1] / 'inject/java/mi/tiktokmi'
        sources = with_network({})
        for name in ('Mine', 'Proof', 'AdminDevice', 'SponsorBlock', 'Updater'):
            sources[f'mi/tiktokmi/{name}.java'] = (root / f'{name}.java').read_text()
        sources.update({
            'android/content/Context.java': 'package android.content;public class Context{public java.io.File getFilesDir(){throw new AssertionError("unexpected storage access");}}',
            'android/app/Activity.java': 'package android.app;public class Activity extends android.content.Context{}',
            'android/os/Looper.java': 'package android.os;public class Looper{public static Looper getMainLooper(){return new Looper();}}',
            'android/os/Handler.java': 'package android.os;public class Handler{public Handler(Looper l){}public void post(Runnable r){r.run();}}',
            'org/json/JSONObject.java': 'package org.json;public class JSONObject{}',
            'mi/tiktokmi/Text.java': 'package mi.tiktokmi;class Text{static String ADMIN_FAILED="unavailable",PROVE_FAILED="unavailable",UPDATE_UNAVAILABLE="unavailable";}',
            'mi/tiktokmi/Screen.java': 'package mi.tiktokmi;class Screen{static int messages;static void say(String s){messages++;}}',
            'mi/tiktokmi/NativeRead.java': 'package mi.tiktokmi;class NativeRead{static Object get(Object o,String name){return null;}}',
            'mi/tiktokmi/Test.java': r'''package mi.tiktokmi;
import java.net.*;
public class Test {
 static void check(boolean value,String why){if(!value)throw new AssertionError(why);}
 public static void main(String[] args)throws Exception{
  URL.setURLStreamHandlerFactory(protocol->new URLStreamHandler(){protected URLConnection openConnection(URL u){throw new AssertionError("network opened");}});
  int[] callbacks={0};
  Mine.ask(()->callbacks[0]++);
  Mine.Said failed=(ok,why)->{check(!ok,"badge write succeeded");callbacks[0]++;};
  Mine.save(Mine.held(),failed);Mine.takeFree(failed);
  Proof.Then proof=(ok,why)->{check(!ok,"proof succeeded");callbacks[0]++;};
  Proof.want(proof);Proof.check("account",proof);Proof.fresh(proof);
  check(callbacks[0]==6,"a legacy callback never finished");
  check(Mine.token().isEmpty()&&!Mine.anything()&&!Proof.proved(),"legacy authority retained");
  SponsorBlock.playing("123");SponsorBlock.attach(null);
  check(!SponsorBlock.enabled()&&!SponsorBlock.soundOn(),"old ad preferences re-enabled requests");
  try{AdminDevice.register();throw new AssertionError("device registered");}catch(AdminDevice.Refused expected){}
  try{AdminDevice.act("look",null);throw new AssertionError("admin request");}catch(AdminDevice.Refused expected){}
  Updater.start(null);Updater.check(null,false);Updater.fetch(null);Updater.resumed(null);
  check(Screen.messages==0&&!Updater.newer()&&!Updater.waiting(null),"automatic updater side effects");
 }
}''',
        })
        run_java(self, sources)
