package com.example.hospitalbooking.data;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
/** Offline demonstration credentials only. No SMS, identity verification or remote account. */
public final class LocalAccountStore {
 private final SharedPreferences prefs;
 public LocalAccountStore(Context c){prefs=c.getSharedPreferences("r2_demo_account",Context.MODE_PRIVATE);}
 public boolean exists(){return prefs.contains("account");}
 public boolean signedIn(){return prefs.getBoolean("signedIn",false);}
 public String name(){return prefs.getString("name","민하진");}
 public String account(){return prefs.getString("account","");}
 private static String hash(String password,byte[] salt){try {
  PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),salt,120000,256);
  try{return Base64.encodeToString(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(),Base64.NO_WRAP);}
  finally{spec.clearPassword();}
 }catch(java.security.GeneralSecurityException e){throw new IllegalStateException("체험 자격 증명 저장 실패",e);}}
 public void create(String name,String account,String password){
  if(exists())throw new IllegalStateException("이 기기에 이미 체험 계정이 있어요. 로그인하거나 설정에서 삭제해 주세요.");
  if(name.trim().isEmpty()||!account.matches("[A-Za-z0-9_]{3,24}")||password.length()<8)throw new IllegalArgumentException("이름, 영문·숫자 3~24자 계정, 8자 이상 비밀번호를 확인해 주세요.");
  byte[] salt=new byte[16];new SecureRandom().nextBytes(salt);
  save(prefs.edit().putString("name",name.trim()).putString("account",account).putString("salt",Base64.encodeToString(salt,Base64.NO_WRAP)).putString("hash",hash(password,salt)).putBoolean("signedIn",true));
 }
 public boolean login(String account,String password){
  if(!exists()||!account().equals(account))return false;
  String actual=hash(password,Base64.decode(prefs.getString("salt",""),Base64.NO_WRAP));
  boolean ok=MessageDigest.isEqual(actual.getBytes(java.nio.charset.StandardCharsets.UTF_8),prefs.getString("hash","").getBytes(java.nio.charset.StandardCharsets.UTF_8));
  if(ok)save(prefs.edit().putBoolean("signedIn",true));return ok;
 }
 public void reset(String account,String code,String password){
  if(!exists()||!account().equals(account)||!"246810".equals(code)||password.length()<8)throw new IllegalArgumentException("체험 계정, 코드 246810, 8자 이상 비밀번호를 확인해 주세요.");
  byte[] salt=new byte[16];new SecureRandom().nextBytes(salt);
  save(prefs.edit().putString("salt",Base64.encodeToString(salt,Base64.NO_WRAP)).putString("hash",hash(password,salt)).putBoolean("signedIn",false));
 }
 public void rename(String name){if(!signedIn()||name.trim().isEmpty())throw new IllegalArgumentException("가상 이름을 입력해 주세요.");save(prefs.edit().putString("name",name.trim()));}
 public void logout(){save(prefs.edit().putBoolean("signedIn",false));}
 public void delete(){save(prefs.edit().clear());}
 private static void save(SharedPreferences.Editor e){if(!e.commit())throw new IllegalStateException("체험 정보를 저장하지 못했습니다.");}
}
