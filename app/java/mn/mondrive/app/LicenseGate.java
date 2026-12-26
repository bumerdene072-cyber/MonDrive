package mn.mondrive.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.content.ClipData;
import android.content.ClipboardManager;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.security.MessageDigest;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;

/** UI gate; the server owns the trial and purchase history. No merchant secrets in the APK. */
final class LicenseGate {
    interface Host { boolean mayShowPayment(); boolean moving(); void onStateChanged(); }
    private static final long SYNC_MS = 30000L;
    private final Context ctx;
    private final Host host;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final String device;
    private final ScrollView panel;
    private final TextView title, detail, message;
    private final ImageView qr;
    private final EditText serial;
    private final Button pay, check, redeem, copy;
    private JSONObject claim;
    private long anchorElapsed = -1L;
    private int boot = -1;
    private boolean running, busy, destroyed, lastAllowed, sessionAnchored;
    private long lastSync = -SYNC_MS;
    private String error = "";
    private boolean invoiceKnown;
    LicenseGate(Context context, FrameLayout root, Host callback) {
        ctx = context; host = callback;
        prefs = ctx.getSharedPreferences("license_receipt_v1", Context.MODE_PRIVATE);
        device = deviceId(ctx);
        panel = new ScrollView(ctx);
        panel.setBackgroundColor(0xFF10191B);
        panel.setFillViewport(true); panel.setClickable(true); panel.setFocusable(true);
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(24),dp(20),dp(24),dp(20));
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.addView(card, new ScrollView.LayoutParams(-1,-2));
        title = label(card, "MonDrive", 26, true);
        detail = label(card,"Лиценз шалгаж байна",16,false);
        qr = new ImageView(ctx); qr.setBackgroundColor(Color.WHITE); qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(dp(190),dp(190)); ql.setMargins(0,dp(12),0,dp(8));
        card.addView(qr,ql); qr.setVisibility(View.GONE);
        pay = button(card,"88,000₮ · QPay QR үүсгэх",new View.OnClickListener(){public void onClick(View v){request("invoice",null);}});
        check = button(card,"Төлбөр шалгах / сэргээх",new View.OnClickListener(){public void onClick(View v){request("check",null);}});
        serial = new EditText(ctx); serial.setTextColor(Color.WHITE); serial.setHintTextColor(0xFFB6C7C3); serial.setHint("Serial key оруулах"); serial.setSingleLine(true); serial.setTextSize(16);
        card.addView(serial,new LinearLayout.LayoutParams(-1,dp(52)));
        redeem = button(card,"Serial key идэвхжүүлэх",new View.OnClickListener(){public void onClick(View v){request("redeem",serial.getText().toString().trim());}});
        TextView code = label(card,"Машины код: "+(device.isEmpty()?"тодорхойгүй":device),12,false);
        code.setTextIsSelectable(true);
        copy = button(card,"Машины код хуулах",new View.OnClickListener(){public void onClick(View v){if(!device.isEmpty())((ClipboardManager)ctx.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("MonDrive device",device));}});
        message = label(card,"",14,false);
        root.addView(panel,new FrameLayout.LayoutParams(-1,-1));
        restore();
        lastAllowed=allowed();
        render();
    }
    private int dp(float n){return Math.round(n*ctx.getResources().getDisplayMetrics().density);}
    private TextView label(LinearLayout l,String value,int size,boolean bold){TextView t=new TextView(ctx);t.setText(value);t.setTextColor(0xFFF0F5F2);t.setTextSize(size);t.setGravity(Gravity.CENTER);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);t.setPadding(0,dp(6),0,dp(6));l.addView(t,new LinearLayout.LayoutParams(-1,-2));return t;}
    private Button button(LinearLayout l,String label, View.OnClickListener click){Button b=new Button(ctx);b.setText(label);b.setAllCaps(false);b.setTextColor(0xFF10191B);b.setBackgroundColor(0xFFF0A83C);b.setOnClickListener(click);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(46));lp.setMargins(0,dp(6),0,dp(4));l.addView(b,lp);return b;}
    private static String deviceId(Context ctx){try{String id=Settings.Secure.getString(ctx.getContentResolver(),Settings.Secure.ANDROID_ID);if(id==null||id.trim().isEmpty())return "";byte[] x=MessageDigest.getInstance("SHA-256").digest(("MonDrive-license-v1:"+id).getBytes("UTF-8"));StringBuilder s=new StringBuilder();for(byte b:x)s.append(String.format(java.util.Locale.US,"%02x",b&255));return s.toString();}catch(Exception e){return "";}}
    private static int bootCount(Context ctx){try{return Settings.Global.getInt(ctx.getContentResolver(),"boot_count");}catch(Exception e){return -1;}}
    private static JSONObject verify(String device,String token)throws Exception{
        String[] p=token.split("\\.",-1);if(p.length!=2||p[0].length()>4096||p[1].length()>1024)throw new SecurityException("bad receipt");
        Signature sig=Signature.getInstance("SHA256withRSA");
        sig.initVerify(KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Base64.decode(LicenseConfig.PUBLIC_KEY,Base64.DEFAULT))));
        sig.update(p[0].getBytes("UTF-8"));if(!sig.verify(Base64.decode(p[1],Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING)))throw new SecurityException("bad signature");
        JSONObject c=new JSONObject(new String(Base64.decode(p[0],Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING),"UTF-8"));
        if(c.getInt("v")!=1||device.isEmpty()||!device.equals(c.getString("device")))throw new SecurityException("wrong device");
        String state=c.getString("status");if(!"active".equals(state)&&!"trial".equals(state)&&!"expired".equals(state))throw new SecurityException("bad state");
        long server=c.getLong("server_time"), until=c.getLong("trial_until");if(server<=0||until<=0||until-server>48L*3600000L)throw new SecurityException("bad time");
        return c;
    }
    private void restore(){try{claim=verify(device,prefs.getString("receipt",""));anchorElapsed=prefs.getLong("anchor",-1);boot=prefs.getInt("boot",-1);}catch(Exception e){claim=null;anchorElapsed=-1;}}
    private boolean trustedAnchor(){return anchorElapsed>=0&&(sessionAnchored||(boot>=0&&boot==bootCount(ctx)));}
    private long remaining(){if(claim==null||!trustedAnchor())return 0;long delta=SystemClock.elapsedRealtime()-anchorElapsed;if(delta<0)return 0;return Math.max(0,claim.optLong("trial_until")-claim.optLong("server_time")-delta);}
    boolean allowed(){if(claim==null)return false;if("active".equals(claim.optString("status")))return true;return "trial".equals(claim.optString("status"))&&remaining()>0;}
    private void accept(String token)throws Exception{JSONObject validated=verify(device,token);claim=validated;anchorElapsed=SystemClock.elapsedRealtime();boot=bootCount(ctx);sessionAnchored=true;prefs.edit().putString("receipt",token).putLong("anchor",anchorElapsed).putInt("boot",boot).commit();}
    // A background radio service must enforce the same signed trial without an Activity.
    static boolean cachedAllowed(Context ctx) {
        try {
            SharedPreferences p=ctx.getSharedPreferences("license_receipt_v1",Context.MODE_PRIVATE);
            JSONObject c=verify(deviceId(ctx),p.getString("receipt",""));
            if("active".equals(c.optString("status")))return true;
            int storedBoot=p.getInt("boot",-1);
            long delta=SystemClock.elapsedRealtime()-p.getLong("anchor",-1);
            return "trial".equals(c.optString("status"))&&storedBoot>=0&&storedBoot==bootCount(ctx)
                    &&p.getLong("anchor",-1)>=0&&delta>=0&&c.getLong("server_time")+delta<c.getLong("trial_until");
        }catch(Exception ex){return false;}
    }
    private void render(){
        if(destroyed)return;
        boolean ok=allowed();
        if(ok||!host.mayShowPayment()){panel.setVisibility(View.GONE);return;}
        panel.setVisibility(View.VISIBLE);panel.bringToFront();
        boolean parked=!host.moving();
        boolean expired=claim!=null&&("expired".equals(claim.optString("status"))||("trial".equals(claim.optString("status"))&&trustedAnchor()&&remaining()==0));
        boolean showPayment=parked&&expired;
        title.setText(expired?"MonDrive · 48 цаг дууссан":"MonDrive · Лиценз");
        detail.setText(!parked?"Төлбөр төлөхийн өмнө машинаа зогсооно уу":!expired?"Интернэтэд холбогдон лицензээ шалгана уу. Анхны бүртгэлээс 48 цаг үнэгүй.":"Нэг удаагийн 88,000₮ төлбөр · нэг төхөөрөмж");
        if(!showPayment)qr.setVisibility(View.GONE);
        else if(qr.getDrawable()!=null)qr.setVisibility(View.VISIBLE);
        pay.setVisibility(showPayment?View.VISIBLE:View.GONE);pay.setEnabled(!busy);
        check.setVisibility(parked?View.VISIBLE:View.GONE);check.setEnabled(!busy);
        serial.setVisibility(showPayment?View.VISIBLE:View.GONE);serial.setEnabled(!busy);
        redeem.setVisibility(showPayment?View.VISIBLE:View.GONE);redeem.setEnabled(!busy);
        copy.setVisibility(parked?View.VISIBLE:View.GONE);
        message.setText(busy?"Сервертэй холбогдож байна…":error);
    }
    void refreshUi(){if(destroyed)return;boolean current=allowed();if(current!=lastAllowed){lastAllowed=current;host.onStateChanged();}render();}
    void start(){if(destroyed)return;if(!running){running=true;ui.removeCallbacks(pulse);ui.post(pulse);}if(!busy)request("status",null);}
    void pause(){running=false;ui.removeCallbacks(pulse);}
    void destroy(){destroyed=true;pause();ui.removeCallbacksAndMessages(null);}
    private final Runnable pulse=new Runnable(){public void run(){if(!running||destroyed)return;refreshUi();if(!busy&&SystemClock.elapsedRealtime()-lastSync>=SYNC_MS)request("status",null);ui.postDelayed(this,1000L);}};
    private void request(final String action,final String key){
        if(destroyed||busy)return;
        if(!"status".equals(action)&&host.moving()){error="Машинаа зогсоосны дараа оролдоно уу";render();return;}
        if(device.isEmpty()){error="Төхөөрөмжийн ID олдсонгүй. Админтай холбогдоно уу.";render();return;}
        if("redeem".equals(action)&&(key==null||key.isEmpty())){error="Serial key оруулна уу";render();return;}
        busy=true;lastSync=SystemClock.elapsedRealtime();render();
        new Thread(new Runnable(){public void run(){JSONObject result=null;String err=null;
            try{JSONObject data=new JSONObject().put("device",device);if(key!=null)data.put("key",key);result=post(action,data);}
            catch(Exception ex){err="Сүлжээ эсвэл лицензийн серверийн алдаа";if(ex instanceof ApiFailure)err=ex.getMessage();}
            final JSONObject response=result;final String e=err;ui.post(new Runnable(){public void run(){if(destroyed)return;busy=false;
                if(e!=null)error=e;
                else try {
                    if("invoice".equals(action)){
                        String state=response.optString("state");
                        if("pending".equals(state)){
                            byte[] raw=Base64.decode(response.getString("qr_image"),Base64.DEFAULT);
                            Bitmap bmp=BitmapFactory.decodeByteArray(raw,0,raw.length);
                            if(bmp==null)throw new SecurityException("bad QR");
                            qr.setImageBitmap(bmp);qr.setVisibility(View.VISIBLE);invoiceKnown=true;error="Утасныхаа банкны апп-аар QR уншуулж төлнө үү";
                        }else if("review".equals(state)||"creating".equals(state)){error="Нэхэмжлэх шалгагдаж байна. Админд хандана уу";}
                        else if("paid".equals(state)){error="Төлбөр баталгаажсан. Лиценз сэргээнэ";request("status",null);}
                    }else {
                        accept(response.getString("receipt"));
                        if("active".equals(claim.optString("status"))) {qr.setImageDrawable(null);qr.setVisibility(View.GONE);serial.setText("");error="";}
                        else if("check".equals(action))error="Төлбөр хараахан баталгаажаагүй";
                        else if(!invoiceKnown)error="";
                    }
                }catch(Exception invalid){error="Лицензийн баталгаа эсвэл QR буруу";}
                refreshUi();
            }});
        }},"license-"+action).start();
    }
    private static final class ApiFailure extends Exception{ApiFailure(String message){super(message);}}
    private JSONObject post(String action,JSONObject data)throws Exception {
        String base=LicenseConfig.API_URL;
        if(!base.startsWith("https://")||base.endsWith("/"))throw new SecurityException("configuration");
        HttpsURLConnection conn=(HttpsURLConnection)new URL(base+"/api/"+action).openConnection();
        conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(10000);conn.setReadTimeout(20000);conn.setRequestMethod("POST");conn.setDoOutput(true);conn.setRequestProperty("Content-Type","application/json");conn.setRequestProperty("Accept","application/json");
        try {byte[] content=data.toString().getBytes("UTF-8");try(OutputStream out=conn.getOutputStream()){out.write(content);}
            int status=conn.getResponseCode();InputStream stream=status==200?conn.getInputStream():conn.getErrorStream();if(stream==null)throw new ApiFailure("Сервер хариу өгөөгүй");
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();try(InputStream in=stream){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(buffer.size()+n>600000)throw new SecurityException("response too large");buffer.write(b,0,n);}}
            JSONObject result=new JSONObject(buffer.toString("UTF-8"));if(status!=200)throw new ApiFailure(result.optString("error","Серверийн алдаа"));return result;
        }finally{conn.disconnect();}
    }
}
