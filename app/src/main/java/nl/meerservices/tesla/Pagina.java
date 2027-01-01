package nl.meerservices.tesla;

final class Pagina {
    private Pagina() { }

    static String html(String via) {
        return DEEL.replace("@VIA@", via);
    }

    private static final String DEEL = """
<!DOCTYPE html><html lang="nl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>Verbonden met je telefoon</title>
<style>body{margin:0;padding:40px;background:#101716;color:#eaf1ef;font:24px/1.5 system-ui,sans-serif}h1{color:#63d2ba;font-size:44px;margin:0 0 8px}p{margin:8px 0}b{font-size:30px}#s{margin-top:24px;color:#a0b2ae}</style></head>
<body><h1>Gelukt, verbonden</h1><p>Deze pagina komt rechtstreeks van je telefoon.</p>
<p>Adres: <b>@VIA@</b></p><p>Vertraging: <b id="v">…</b></p><p>Snelheid: <b id="m">…</b></p><p id="s">Bezig met meten…</p>
<script>
(async()=>{const $=i=>document.getElementById(i);try{
const t=[];for(let i=0;i<12;i++){const a=performance.now();await(await fetch("/ping?"+i,{cache:"no-store"})).text();t.push(performance.now()-a)}
t.sort((a,b)=>a-b);const v=Math.round(t[6]);$("v").textContent=v+" ms";
const a=performance.now(),d=await(await fetch("/data",{cache:"no-store"})).arrayBuffer(),m=Math.round(d.byteLength*8/1e6/((performance.now()-a)/1000));
$("m").textContent=m+" Mbit/s";$("s").textContent=m>=10&&v<=100?"Snel genoeg om je scherm te spiegelen.":"Traag. Spiegelen kan haperen.";
await fetch("/uitslag?"+encodeURIComponent("Via @VIA@: "+v+" ms, "+m+" Mbit/s"));
}catch(e){$("s").textContent="De meting stopte: "+e.message}})();
</script></body></html>
""";
}
