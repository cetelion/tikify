package hu.sajat.zene

object Js {
    /** Háttérbarát oldal: az oldal ne érzékelje, hogy rejtett; videó vége esemény → ZeneBridge.ended(); loop kikapcsolva */
    const val BG = """(function(){if(window.__z)return;window.__z=1;
try{Object.defineProperty(document,'hidden',{get:function(){return false}});
Object.defineProperty(document,'visibilityState',{get:function(){return 'visible'}});}catch(e){}
document.addEventListener('visibilitychange',function(e){e.stopImmediatePropagation()},true);
setInterval(function(){document.querySelectorAll('video').forEach(function(v){v.loop=false;
if(!v.__z){v.__z=1;v.addEventListener('ended',function(){ZeneBridge.ended()})}})},1000);})();"""

    /** A képernyő közepén lévő videó hangjának neve és linkje */
    const val INFO = """(function(){
function pick(sel){var best=null,bd=1e9;[].slice.call(document.querySelectorAll(sel)).forEach(function(a){
var r=a.getBoundingClientRect();if(r.width>0){var d=Math.abs((r.top+r.bottom)/2-innerHeight/2);if(d<bd){bd=d;best=a}}});return best}
var m=pick('a[href*="/music/"]'),v=pick('a[href*="/video/"]');
var link=location.href.indexOf('/video/')>0?location.href:(v?v.href:location.href);
return JSON.stringify({sound:m?m.innerText:(document.title||''),link:link})})()"""

    const val PAUSE = "document.querySelectorAll('video').forEach(function(v){v.pause()})"
    const val TOGGLE = "document.querySelectorAll('video').forEach(function(v){v.paused?v.play():v.pause()})"
}
