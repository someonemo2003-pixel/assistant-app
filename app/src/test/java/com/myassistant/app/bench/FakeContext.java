package com.myassistant.app.bench;
import android.content.*; import java.io.File; import java.util.*;
/** Test stand-in: preferences in memory, files in a temp folder, no system services. */
public class FakeContext extends ContextWrapper {
  private final Map<String,SharedPreferences> prefs = new HashMap<>(); private final File dir;
  public FakeContext(File dir){ super(null); this.dir=dir; dir.mkdirs(); }
  @Override public Context getApplicationContext(){ return this; }
  @Override public File getFilesDir(){ return dir; } @Override public File getCacheDir(){ return dir; }
  @Override public String getPackageName(){ return "bench"; }
  @Override public Object getSystemService(String n){ return null; }
  @Override public synchronized SharedPreferences getSharedPreferences(String n,int mode){ return prefs.computeIfAbsent(n,k->new P()); }
  static class P implements SharedPreferences {
    final Map<String,Object> m = Collections.synchronizedMap(new HashMap<>());
    public Map<String,?> getAll(){return new HashMap<>(m);} 
    @SuppressWarnings("unchecked") private <T> T g(String k,T d){ Object v=m.get(k); return v==null?d:(T)v; }
    public String getString(String k,String d){return g(k,d);} public Set<String> getStringSet(String k,Set<String> d){return g(k,d);}
    public int getInt(String k,int d){return g(k,d);} public long getLong(String k,long d){return g(k,d);} public float getFloat(String k,float d){return g(k,d);} public boolean getBoolean(String k,boolean d){return g(k,d);} 
    public boolean contains(String k){return m.containsKey(k);} 
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){} public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){}
    public Editor edit(){ return new Editor(){
      private Editor s(String k,Object v){ if(v==null)m.remove(k); else m.put(k,v); return this; }
      public Editor putString(String k,String v){return s(k,v);} public Editor putStringSet(String k,Set<String> v){return s(k,v);} public Editor putInt(String k,int v){return s(k,v);} public Editor putLong(String k,long v){return s(k,v);} public Editor putFloat(String k,float v){return s(k,v);} public Editor putBoolean(String k,boolean v){return s(k,v);} 
      public Editor remove(String k){m.remove(k);return this;} public Editor clear(){m.clear();return this;} public boolean commit(){return true;} public void apply(){} }; }
  }
}
