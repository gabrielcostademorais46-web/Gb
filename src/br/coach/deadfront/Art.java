package br.coach.deadfront;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.*;

/** Fotos (Cloudflare, cota grátis), desenhos SVG e modelos OBJ. */
class Art {
    private static final Pattern PHOTO = Pattern.compile("(?m)^FOTO:[ \t]*(.+)$");
    private static final Pattern MARK = Pattern.compile("\\[foto:(foto_\\d+\\.jpg)\\]");
    private static final Pattern HEAVY = Pattern.compile(
            "c[oó]dig|program|script|\\bjogo|\\bbug|\\berro|unity|godot|unreal|roblox|\\bjava|python|html|desenh|\\blogo|\\b3d\\b|modelo|realis",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** Pedidos de código, jogo ou arte pensam mais antes de responder. */
    static boolean heavy(String question) { return HEAVY.matcher(question).find(); }

    static String photoPrompt(String answer) {
        Matcher m = PHOTO.matcher(answer);
        return m.find() ? m.group(1).trim() : null;
    }

    static String photoFile(String text) {
        Matcher m = MARK.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    /** Primeiro bloco ```lang da resposta, ou null. */
    static String block(String text, String lang) {
        Matcher m = Pattern.compile("(?ims)^[ \t]*```" + lang + "[ \t]*\\r?\\n(.*?)^[ \t]*```").matcher(text);
        return m.find() ? m.group(1).trim() : null;
    }

    /** Texto do balão: o código da arte e o pedido interno da foto não precisam aparecer. */
    static String shown(String text) {
        String s = text.replaceAll("(?ims)^[ \t]*```(svg|obj)[ \t]*\\r?\\n.*?(^[ \t]*```[ \t]*$|\\z)", "(arte criada)");
        s = PHOTO.matcher(s).replaceAll("");
        return MARK.matcher(s).replaceAll("").trim();
    }

    /** Chamada bloqueante. Devolve um JPEG. */
    static byte[] photo(String account, String token, String prompt) throws IOException, JSONException {
        URL url = new URL("https://api.cloudflare.com/client/v4/accounts/" + account
                + "/ai/run/@cf/black-forest-labs/flux-1-schnell");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(90000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Authorization", "Bearer " + token);
            String p = prompt.length() > 2048 ? prompt.substring(0, 2048) : prompt;
            OutputStream out = c.getOutputStream();
            out.write(new JSONObject().put("prompt", p).put("steps", 8).toString().getBytes("UTF-8"));
            out.close();
            int code = c.getResponseCode();
            if (code == 429) throw new IOException("A cota grátis de fotos de hoje acabou. Ela volta às 21h (horário de Brasília).");
            if (code == 401 || code == 403 || code == 404)
                throw new IOException("O Cloudflare recusou. Confira o ID da conta e o token.");
            if (code >= 400) throw new IOException("O gerador de fotos falhou (erro " + code + ").");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            InputStream in = c.getInputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) bytes.write(b, 0, n);
            in.close();
            String image = new JSONObject(bytes.toString("UTF-8")).getJSONObject("result").getString("image");
            return java.util.Base64.getMimeDecoder().decode(image);
        } finally {
            c.disconnect();
        }
    }

    private static String b64(String s) {
        try { return java.util.Base64.getEncoder().encodeToString(s.getBytes("UTF-8")); }
        catch (UnsupportedEncodingException e) { throw new IllegalStateException(e); }
    }

    /**
     * Página que mostra a arte e exporta em 1K, 2K ou 4K. kind: "img" (data URL), "svg" ou "obj".
     * O conteúdo vem da IA, então entra só em base64: SVG dentro de <img> não executa scripts.
     */
    static String page(String kind, String data) {
        String src = kind.equals("img") ? data : b64(kind.equals("svg") && !data.contains("xmlns=")
                ? data.replaceFirst("<svg", "<svg xmlns=\"http://www.w3.org/2000/svg\"") : data);
        return "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<style>body{margin:0;background:#121212;color:#eee;font:16px sans-serif;text-align:center}"
                + "canvas{max-width:100%;max-height:75vh;touch-action:none}button{margin:6px;padding:12px 16px;"
                + "border:0;border-radius:20px;background:#f0914a;color:#1a100a}</style>"
                + "<canvas id=c width=1024 height=1024></canvas><div id=bar></div><script>\n"
                + "const KIND='" + kind + "',SRC='" + src + "';\n" + SCRIPT + "</script>";
    }

    private static final String SCRIPT =
            "const c=document.getElementById('c'),bar=document.getElementById('bar');\n"
            + "const text=()=>new TextDecoder().decode(Uint8Array.from(atob(SRC),x=>x.charCodeAt(0)));\n"
            + "let img,V=[],F=[],ax=-0.4,ay=0.6;\n"
            + "function fail(m){bar.textContent=m}\n"
            + "function draw(cv){const g=cv.getContext('2d'),W=cv.width,H=cv.height;g.clearRect(0,0,W,H);\n"
            + " if(KIND!=='obj'){g.drawImage(img,0,0,W,H);return}\n"
            + " g.fillStyle='#1b1b1b';g.fillRect(0,0,W,H);\n"
            + " const P=V.map(v=>{let x=v[0]*Math.cos(ay)+v[2]*Math.sin(ay),z=-v[0]*Math.sin(ay)+v[2]*Math.cos(ay),"
            + "y=v[1]*Math.cos(ax)-z*Math.sin(ax);z=v[1]*Math.sin(ax)+z*Math.cos(ax);return[x,y,z]});\n"
            + " F.map(f=>({f,z:f.v.reduce((s,i)=>s+P[i][2],0)/f.v.length})).sort((a,b)=>a.z-b.z).forEach(({f})=>{\n"
            + "  const a=P[f.v[0]],b=P[f.v[1]],d=P[f.v[2]],u=[b[0]-a[0],b[1]-a[1],b[2]-a[2]],w=[d[0]-a[0],d[1]-a[1],d[2]-a[2]];\n"
            + "  const n=[u[1]*w[2]-u[2]*w[1],u[2]*w[0]-u[0]*w[2],u[0]*w[1]-u[1]*w[0]];\n"
            + "  const l=0.35+0.65*Math.abs(n[0]*0.3+n[1]*0.5+n[2]*0.8)/(Math.hypot(...n)*0.99||1);\n"
            + "  g.fillStyle=g.strokeStyle='rgb('+f.c.map(k=>Math.min(255,Math.round(k*l))).join()+')';g.beginPath();\n"
            + "  f.v.forEach((i,j)=>g[j?'lineTo':'moveTo'](W/2+P[i][0]*W*0.42,H/2-P[i][1]*H*0.42));g.closePath();g.fill();g.stroke()})}\n"
            + "function load(){if(KIND==='obj'){const colors={};let col=[240,145,74];\n"
            + "  for(const line of text().split('\\n')){const p=line.trim().split(/\\s+/);\n"
            + "   if(p[0]==='v')V.push(p.slice(1,4).map(Number));\n"
            // Cor por material no próprio nome: usemtl cor_RRGGBB.
            + "   else if(p[0]==='usemtl'){const m=/([0-9a-f]{6})/i.exec(p[1]||'');if(m)col=[0,2,4].map(i=>parseInt(m[1].substr(i,2),16))}\n"
            + "   else if(p[0]==='f'){const v=p.slice(1).map(s=>{const i=parseInt(s);return i<0?V.length+i:i-1});\n"
            + "    if(v.length>2&&v.every(i=>V[i]))F.push({v,c:col})}}\n"
            + "  if(!F.length)return fail('Não consegui ler este modelo. Peça para refazer.');\n"
            + "  const lo=[0,1,2].map(k=>Math.min(...V.map(v=>v[k]))),hi=[0,1,2].map(k=>Math.max(...V.map(v=>v[k])));\n"
            + "  const s=2/(Math.hypot(...[0,1,2].map(k=>hi[k]-lo[k]))||1);V=V.map(v=>v.map((x,k)=>(x-(lo[k]+hi[k])/2)*s));draw(c);ready();return}\n"
            + " img=new Image();img.onload=()=>{const r=img.width/img.height||1;c.width=r>=1?1024:Math.round(1024*r);\n"
            + "  c.height=r>=1?Math.round(1024/r):1024;draw(c);ready()};\n"
            + " img.onerror=()=>fail('Não consegui abrir este desenho. Peça para refazer.');\n"
            + " img.src=KIND==='svg'?'data:image/svg+xml;base64,'+SRC:SRC}\n"
            + "function button(label,run){const b=document.createElement('button');b.textContent=label;b.onclick=run;bar.appendChild(b)}\n"
            + "function exportAt(size){try{const k=size/Math.max(c.width,c.height),o=document.createElement('canvas');\n"
            + "  o.width=Math.round(c.width*k);o.height=Math.round(c.height*k);draw(o);\n"
            + "  const jpg=KIND==='img',url=o.toDataURL(jpg?'image/jpeg':'image/png',0.95);\n"
            + "  Aurora.save(jpg?'jpg':'png',url.slice(url.indexOf(',')+1))}catch(e){Aurora.problem('Este celular não aguentou esse tamanho.')}}\n"
            + "function ready(){[['1K',1024],['2K',2048],['4K',4096]].forEach(s=>button('Salvar '+s[0],()=>exportAt(s[1])));\n"
            + " if(KIND!=='img')button('Salvar .'+KIND,()=>Aurora.save(KIND,SRC))}\n"
            + "let last;c.onpointerdown=e=>{last=[e.clientX,e.clientY];c.setPointerCapture(e.pointerId)};\n"
            + "c.onpointerup=()=>last=null;c.onpointermove=e=>{if(KIND!=='obj'||!last)return;\n"
            + " ay+=(e.clientX-last[0])/100;ax+=(e.clientY-last[1])/100;last=[e.clientX,e.clientY];draw(c)};\n"
            + "load();\n";
}
