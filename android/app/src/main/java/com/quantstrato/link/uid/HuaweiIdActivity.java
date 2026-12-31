package com.quantstrato.link.uid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONTokener;

/** Isolated official Huawei login page; explicitly reads only visible, labelled numeric UID. */
public final class HuaweiIdActivity extends Activity {
    public static final String EXTRA_HUAWEI_UID = "huawei_uid";
    // Direct navigation lets the official site handle its own sign-in and return URL.
    public static final String HOME = "https://developer.huawei.com/consumer/cn/personalcenter/myInfo/personalInfo";
    private WebView web;
    private TextView status, address;
    private Button copy, use;
    private String uid;
    private boolean closed;
    private int session;

    private static boolean official(Uri uri) {
        if (uri==null || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo()!=null || (uri.getPort()!=-1 && uri.getPort()!=443)) return false;
        String h=uri.getHost(); if(h==null) return false;
        h=h.toLowerCase(java.util.Locale.ROOT);
        return h.equals("huawei.com")||h.endsWith(".huawei.com")||h.equals("hicloud.com")||h.endsWith(".hicloud.com");
    }
    private static boolean developer(Uri uri) {
        if(!official(uri))return false; String h=uri.getHost().toLowerCase(java.util.Locale.ROOT);
        return h.equals("developer.huawei.com")||h.equals("developer.hicloud.com")||h.equals("agc.huawei.com");
    }
    private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private Button button(String t, android.view.View.OnClickListener listener){
        Button b=new Button(this);b.setText(t);b.setTextSize(13);b.setAllCaps(false);b.setOnClickListener(listener);return b;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(dp(8),dp(6),dp(8),dp(6));
        page.setBackgroundColor(Color.WHITE);
        address=new TextView(this);address.setTextColor(0xff1565c0);address.setText("华为官方开发者联盟 · HTTPS");page.addView(address);
        status=new TextView(this);status.setTextColor(Color.BLACK);status.setText("已直接打开官方个人信息页。按页面提示登录，看到“开发者ID”后点完成登录。");page.addView(status);
        LinearLayout nav=new LinearLayout(this);
        nav.addView(button("完成登录，读取ID",v->extract()),new LinearLayout.LayoutParams(0,dp(48),1.6f));
        nav.addView(button("手动输入",v->manual()),new LinearLayout.LayoutParams(0,dp(48),1f));
        nav.addView(button("返回",v->finish()),new LinearLayout.LayoutParams(0,dp(48),.7f));
        page.addView(nav);
        LinearLayout row=new LinearLayout(this);
        copy=button("复制 ID",v->{if(uid!=null){ClipboardManager c=(ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);if(c!=null){ClipData d=ClipData.newPlainText("华为账号 UID",uid);if(Build.VERSION.SDK_INT>=33){android.os.PersistableBundle e=new android.os.PersistableBundle();e.putBoolean("android.content.extra.IS_SENSITIVE",true);d.getDescription().setExtras(e);}c.setPrimaryClip(d);status.setText("已复制。可返回互联页并使用。");}}});
        use=button("使用此 ID",v->{if(uid!=null){Intent result=new Intent();result.putExtra(EXTRA_HUAWEI_UID,uid);setResult(RESULT_OK,result);finish();}});
        copy.setEnabled(false);use.setEnabled(false);
        row.addView(button("打开个人信息页",v->openPersonalInfo()),new LinearLayout.LayoutParams(0,dp(44),1.2f));
        row.addView(copy,new LinearLayout.LayoutParams(0,dp(44),1f));row.addView(use,new LinearLayout.LayoutParams(0,dp(44),1f));page.addView(row);
        web=new WebView(this);WebSettings s=web.getSettings();
        s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);s.setAllowUniversalAccessFromFileURLs(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setSaveFormData(false);s.setCacheMode(WebSettings.LOAD_NO_CACHE);s.setSupportMultipleWindows(false);
        if(Build.VERSION.SDK_INT>=26){s.setSafeBrowsingEnabled(true);web.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);}
        WebView.setWebContentsDebuggingEnabled(false);
        // Request desktop layout, because developer account cards may be hidden on small screens.
        s.setUserAgentString(s.getUserAgentString().replace(" Mobile",""));s.setUseWideViewPort(true);s.setLoadWithOverviewMode(true);s.setBuiltInZoomControls(true);s.setDisplayZoomControls(false);
        web.setWebViewClient(new WebViewClient(){
            public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest req) {
                if(!req.isForMainFrame()) return false;
                if(official(req.getUrl())) return false;
                status.setText("已拦截非华为 HTTPS 页面；请回到官网。");return true;
            }
            public boolean shouldOverrideUrlLoading(WebView w,String url){return !official(Uri.parse(url));}
            public void onPageStarted(WebView w,String u,android.graphics.Bitmap icon){
                session++;
                Uri uri=Uri.parse(u);
                if(!official(uri)){w.stopLoading();status.setText("已停止非华为官网跳转。");return;}
                address.setText("HTTPS · "+uri.getHost());
            }
            public void onReceivedSslError(WebView w,SslErrorHandler handler,SslError error){handler.cancel();status.setText("TLS 验证失败，已停止。不允许继续。");}
        });
        page.addView(web,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));
        setContentView(page);
        CookieManager cm=CookieManager.getInstance();cm.setAcceptCookie(true);cm.setAcceptThirdPartyCookies(web,false);
        cm.removeAllCookies(ok->{if(!closed&&web!=null){cm.flush();web.loadUrl(HOME);}});
    }
    private void openPersonalInfo(){
        if(!closed&&web!=null){uid=null;copy.setEnabled(false);use.setEnabled(false);status.setText("正在打开华为官方个人信息页…");web.loadUrl(HOME);}
    }
    private void selected(String v){
        uid=v;copy.setEnabled(true);use.setEnabled(true);
        status.setText("已获得 17 位 ID："+v.substring(0,3)+"••••••••••"+v.substring(13)+"。请确认与运动健康同一账号。");
    }
    private void extract(){
        if(web==null||web.getUrl()==null || !developer(Uri.parse(web.getUrl()))){
            status.setText("请先完成华为网页登录。如果未回到个人信息页，点“打开个人信息页”；也可手动输入。");return;
        }
        final int generation=session;
        status.setText("正在读取页面明确标注的开发者 ID…");
        web.evaluateJavascript(UidParser.extractionScript(),raw->{
            if(closed||web==null||generation!=session||web.getUrl()==null||!developer(Uri.parse(web.getUrl())))return;
            try {
                Object outer=new JSONTokener(raw).nextValue();if(!(outer instanceof String))throw new IllegalArgumentException();
                JSONArray values=new JSONArray((String)outer);
                String v=values.length()==1?UidParser.normalizeManual(values.getString(0)):null;
                if(v!=null){selected(v);return;}
                status.setText(values.length()>1?"发现多个开发者 ID，不能自动确定。请手动输入同一华为账号的 ID。":"没有找到明确标注的 17 位 ID。请点“打开个人信息页”，待个人信息加载后再读取；也可手动输入。");
            }catch(Exception e){status.setText("当前页面无法识别 ID，请点“打开个人信息页”或手动输入。");}
        });
    }
    private void manual(){
        EditText input=new EditText(this);input.setSingleLine();input.setInputType(InputType.TYPE_CLASS_NUMBER);input.setHint("仅17位数字");
        AlertDialog d=new AlertDialog.Builder(this).setTitle("手动输入开发者 ID").setMessage("必须为绑定运动健康的同一华为账号 UID，不是密码、App ID 或手机号。").setView(input).setNegativeButton("取消",null).setPositiveButton("确认",null).create();
        d.setOnShowListener(v->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{String x=UidParser.normalizeManual(input.getText().toString());if(x==null){input.setError("必须为17位数字");return;}selected(x);d.dismiss();}));d.show();
    }
    @Override public void onBackPressed(){if(web!=null&&web.canGoBack()){web.goBack();}else finish();}
    @Override protected void onDestroy(){
        closed=true;uid=null;
        if(web!=null){web.stopLoading();web.clearHistory();web.clearFormData();web.clearCache(true);web.destroy();web=null;}
        WebStorage.getInstance().deleteAllData();
        CookieManager cm=CookieManager.getInstance();cm.removeAllCookies(ok->cm.flush());
        super.onDestroy();
    }
}
