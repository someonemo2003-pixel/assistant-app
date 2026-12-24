package android.content;
import java.util.*;
/** Test stand-in: a plain map. */
public final class ContentValues {
  public final LinkedHashMap<String,Object> m = new LinkedHashMap<>();
  public ContentValues() {} public ContentValues(int n) {}
  public void put(String k, String v){m.put(k,v);} public void put(String k, Long v){m.put(k,v);} public void put(String k, Integer v){m.put(k,v);}
  public void put(String k, Double v){m.put(k,v);} public void put(String k, Float v){m.put(k,v);} public void put(String k, Boolean v){m.put(k, v==null?null:(v?1:0));}
  public void put(String k, byte[] v){m.put(k,v);} public void putNull(String k){m.put(k,null);}
  public int size(){return m.size();}
}
