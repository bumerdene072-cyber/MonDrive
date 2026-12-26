// Runtime compatibility for the site's own styles. No bundled Catflix assets.
// Only active on catflix.mov; original CSS is retained if a replacement cannot load.
(function () {
  'use strict';
  if (!/(^|\.)catflix\.mov$/i.test(location.hostname)) return;
  if (window.__mondriveCatflixFit) return;

  var supported = function (p, v) {
    try { return !!window.CSS && CSS.supports(p, v); } catch (_) { return false; }
  };
  var layerOK = typeof window.CSSLayerBlockRule !== 'undefined';
  var rangeOK = matchMedia('(width >= 0px)').matches;
  var colorOK = supported('color', 'oklch(60% 0.1 100)');
  var mixOK = supported('color', 'color-mix(in oklab, red 50%, transparent)');
  var dynamicOK = supported('height', '100dvh');
  var gradientOK = supported('background-image', 'linear-gradient(in oklab, red, blue)');
  var needsFix = !(layerOK && rangeOK && colorOK && mixOK && dynamicOK && gradientOK);
  var lastWidth = 0;
  window.__mondriveCatflixFit = function (physicalWidth) {
    if (!(physicalWidth > 0)) return;
    var width = Math.max(240, Math.round(physicalWidth / (window.devicePixelRatio || 1)));
    if (lastWidth === width) return;
    lastWidth = width;
    var target = Math.min(width, 420);
    var scale = width / target;
    var meta = document.querySelector('meta[name=viewport]');
    if (!meta) {
      meta = document.createElement('meta');
      meta.name = 'viewport';
      document.head.appendChild(meta);
    }
    // Explicit fit-to-width scale: a fixed width alone leaves a narrow column on old WebViews.
    meta.content = 'width=' + target + ', initial-scale=' + scale.toFixed(4) +
      ', minimum-scale=0.25, maximum-scale=' + Math.max(5, scale * 3).toFixed(3) +
      ', user-scalable=yes, viewport-fit=cover';
  };

  function endOf(text, start, open, close) {
    var depth = 1, quote = '';
    for (var i = start + 1; i < text.length; i++) {
      var c = text[i];
      if (quote) {
        if (c === '\\') i++;
        else if (c === quote) quote = '';
      } else if (c === '"' || c === "'") quote = c;
      else if (c === '/' && text[i+1] === '*') {
        var j = text.indexOf('*/', i+2);
        if (j < 0) return -1;
        i = j+1;
      } else if (c === open) depth++;
      else if (c === close && --depth === 0) return i;
    }
    return -1;
  }
  // CSS layers are ignored as a whole on Chromium <99; recover rules in sheet order.
  function flattenLayers(text) {
    var re = /@layer(?:\s+[\w.,\s-]+)?\s*([;{])/gi, m;
    while ((m = re.exec(text))) {
      if (m[1] === ';') {
        text = text.slice(0, m.index) + text.slice(re.lastIndex);
      } else {
        var end = endOf(text, re.lastIndex-1, '{', '}');
        if (end < 0) break;
        text = text.slice(0, m.index) + text.slice(re.lastIndex, end) + text.slice(end+1);
      }
      re.lastIndex = m.index;
    }
    return text;
  }
  function legacyRanges(text) {
    return text.replace(/\(\s*(width|height|aspect-ratio)\s*(>=|<=|>|<)\s*([\d.]+(?:px|rem|em|vh|vw)?(?:\s*\/\s*[\d.]+)?)\s*\)/gi,
      function (_, p, op, value) {
        if (op.length === 1 && /px$/.test(value)) value = (parseFloat(value) + (op === '>' ? .02 : -.02)) + 'px';
        return '(' + (op[0] === '>' ? 'min-' : 'max-') + p + ':' + value + ')';
      })
      .replace(/\(\s*([\d.]+(?:px|rem|em))\s*(<=|>=|<|>)\s*(width|height)\s*\)/gi,
      function (_, value, op, p) { return '(' + (op[0] === '<' ? 'min-' : 'max-') + p + ':' + value + ')'; });
  }
  function clamp(x) { return Math.max(0, Math.min(1, x)); }
  function rgba(r,g,b,a) { return 'rgba('+Math.round(r)+','+Math.round(g)+','+Math.round(b)+','+clamp(a).toFixed(4)+')'; }
  function oklch(_, L, C, H, A) {
    L = parseFloat(L)/(L.indexOf('%') >= 0 ? 100 : 1);
    C = parseFloat(C)/(C.indexOf('%') >= 0 ? 250 : 1);
    H = parseFloat(H)*Math.PI/180;
    var a = C*Math.cos(H), b = C*Math.sin(H);
    var l = Math.pow(L+.3963377774*a+.2158037573*b,3),
      m = Math.pow(L-.1055613458*a-.0638541728*b,3),
      s = Math.pow(L-.0894841775*a-1.291485548*b,3);
    function ch(x) { return 255*clamp(x<=.0031308?12.92*x:1.055*Math.pow(x,1/2.4)-.055); }
    return rgba(ch(4.0767416621*l-3.3077115913*m+.2309699292*s),
      ch(-1.2684380046*l+2.6097574011*m-.3413193965*s),
      ch(-.0041960863*l-.7034186147*m+1.707614701*s),
      A ? parseFloat(A)/(A.indexOf('%')>=0?100:1) : 1);
  }
  function baseConvert(text) {
    if (!layerOK) text = flattenLayers(text);
    if (!rangeOK) text = legacyRanges(text);
    if (!colorOK) text = text.replace(/oklch\(\s*([-\d.]+%?)\s+([-\d.]+%?)\s+([-\d.]+)(?:deg)?(?:\s*\/\s*([\d.]+%?))?\s*\)/gi, oklch);
    if (!dynamicOK) text = text.replace(/(\d(?:\.\d+)?)\s*(?:dvh|svh|lvh)\b/gi,'$1vh')
      .replace(/(\d(?:\.\d+)?)\s*(?:dvw|svw|lvw)\b/gi,'$1vw');
    if (!gradientOK) text = text.replace(/(gradient\()\s*in\s+(?:oklab|lab|srgb|oklch|lch)\s*,\s*/gi,'$1')
      .replace(/(to\s+(?:top|bottom|left|right)(?:\s+(?:left|right|top|bottom))?|[-\d.]+deg)\s+in\s+(?:oklab|lab|srgb|oklch|lch)\b/gi,'$1');
    return text;
  }
  function splitTop(s) {
    var parts=[], p=0, start=0, quote='';
    for(var i=0;i<s.length;i++){
      var c=s[i];
      if(quote){if(c==='\\')i++;else if(c===quote)quote='';}
      else if(c==='"'||c==="'")quote=c;
      else if(c==='(')p++;
      else if(c===')')p--;
      else if(c===','&&p===0){parts.push(s.slice(start,i).trim());start=i+1;}
    }
    parts.push(s.slice(start).trim()); return parts;
  }
  var ctx;
  function parseColor(s, root, body, depth) {
    if (depth>5) return null;
    s=s.trim();
    var v=s.match(/^var\(\s*(--[\w-]+)\s*(?:,([\s\S]+))?\)$/);
    if(v){
      var val=(root.getPropertyValue(v[1]) || (body&&body.getPropertyValue(v[1])) || v[2] || '').trim();
      return val ? parseColor(val,root,body,depth+1) : null;
    }
    if(s==='transparent')return [0,0,0,0];
    if(!ctx){try{ctx=document.createElement('canvas').getContext('2d')}catch(_){return null}}
    if(!ctx)return null;
    // Canvas resolves ordinary CSS color names, hex and rgb/rgba.
    ctx.fillStyle='#010203';ctx.fillStyle=s;var a=ctx.fillStyle;
    if(a==='#010203'&&s.toLowerCase()!=='#010203'){ctx.fillStyle='#040506';ctx.fillStyle=s;if(ctx.fillStyle==='#040506')return null;a=ctx.fillStyle;}
    var h=a.match(/^#([0-9a-f]{6})$/i);
    if(h)return [parseInt(h[1].slice(0,2),16),parseInt(h[1].slice(2,4),16),parseInt(h[1].slice(4,6),16),1];
    h=a.match(/^rgba?\(\s*([\d.]+)\s*,\s*([\d.]+)\s*,\s*([\d.]+)(?:\s*,\s*([\d.]+))?\s*\)$/i);
    return h?[+h[1],+h[2],+h[3],h[4]===undefined?1:+h[4]]:null;
  }
  function mixedFallback(text, root, body) {
    if(mixOK)return text;
    var re=/color-mix\(/gi,m;
    while((m=re.exec(text))){
      var end=endOf(text,re.lastIndex-1,'(',')');if(end<0)break;
      var args=splitTop(text.slice(re.lastIndex,end));
      if(args.length!==3){re.lastIndex=end+1;continue;}
      var colors=args.slice(1).map(function(x){
        var q=x.match(/\s+([\d.]+)%\s*$/);
        return {value:q?x.slice(0,q.index).trim():x, weight:q?parseFloat(q[1])/100:null};
      });
      var x=colors[0],y=colors[1];
      if(x.weight===null)x.weight=y.weight===null?.5:1-y.weight;
      if(y.weight===null)y.weight=1-x.weight;
      var sum=x.weight+y.weight;
      if(sum<=0){re.lastIndex=end+1;continue;}
      var c=parseColor(x.value,root,body,0),d=parseColor(y.value,root,body,0),fixed;
      if(c&&d){
        var wa=x.weight/sum*c[3],wb=y.weight/sum*d[3],alpha=wa+wb;
        fixed=alpha?rgba((c[0]*wa+d[0]*wb)/alpha,(c[1]*wa+d[1]*wb)/alpha,(c[2]*wa+d[2]*wb)/alpha,alpha*Math.min(1,sum)):'transparent';
      }else{
        // Preserve the dominant usable CSS color if a local/theme variable is unavailable.
        var dominant=x.weight>=y.weight?x:y, other=dominant===x?y:x;
        fixed=dominant.value==='transparent'?'transparent':dominant.value;
        if(other.value==='transparent'&&dominant.weight<.7)fixed='rgba(128,128,128,'+clamp(dominant.weight).toFixed(3)+')';
        if(fixed.indexOf('color-mix(')>=0){re.lastIndex=end+1;continue;}
      }
      text=text.slice(0,m.index)+fixed+text.slice(end+1);
      re.lastIndex=m.index+fixed.length;
    }
    return text;
  }
  if(!needsFix)return;
  var records=[], seen=new WeakMap(), busy=false, pending=false, timer;
  function absoluteUrls(text,base) {
    return text.replace(/url\(\s*(['"]?)([^)'"]+)\1\s*\)/gi,function(m,q,u){
      if(/^(?:data:|blob:|#)/i.test(u.trim()))return m;
      try{return 'url("'+new URL(u.trim(),base).href+'")';}catch(_){return m;}
    });
  }
  function readSheet(n) {
    if(n.tagName==='STYLE')return Promise.resolve(n.textContent||'');
    var url;
    try{url=new URL(n.href,location.href);}catch(_){return Promise.resolve('');}
    if(url.origin!==location.origin||url.protocol!=='https:'||!(/\.css$/i.test(url.pathname)))return Promise.resolve('');
    return fetch(url.href,{credentials:'same-origin'}).then(function(r){
      if(!r.ok)throw Error('CSS '+r.status);return r.text();
    }).then(function(s){return s.length<2500000?s:'';});
  }
  function install(n,raw) {
    if(!raw||!n.parentNode)return;
    var fixed=baseConvert(raw);
    if(n.href)fixed=absoluteUrls(fixed,n.href);
    if(fixed===raw && (mixOK||raw.indexOf('color-mix(')<0))return;
    var st=document.createElement('style');
    st.setAttribute('data-mondrive-cat-compat','1');
    st.media=n.media||'';
    var nonce=n.nonce||(document.querySelector('style[nonce]')||{}).nonce;
    if(nonce)st.nonce=nonce;
    st.textContent=fixed;
    n.parentNode.insertBefore(st,n.nextSibling);
    try {
      if(!st.sheet||!st.sheet.cssRules.length){st.remove();return;}
      if(n.sheet)n.sheet.disabled=true;
      if(n.tagName==='LINK')n.disabled=true;
      records.push({original:n,style:st,base:fixed});
    }catch(_){st.remove();}
  }
  function recolor() {
    if(mixOK)return;
    var root=getComputedStyle(document.documentElement), body=document.body?getComputedStyle(document.body):null;
    records=records.filter(function(r){return r.style.isConnected&&r.original.isConnected;});
    var converted=records.map(function(r){return mixedFallback(r.base,root,body);});
    records.forEach(function(r,i){if(r.style.textContent!==converted[i])r.style.textContent=converted[i];});
  }
  function scan(){
    if(busy){pending=true;return;}busy=true;
    var jobs=[];
    Array.prototype.forEach.call(document.querySelectorAll('link[rel~="stylesheet"],style'),function(n){
      if(n.hasAttribute('data-mondrive-cat-compat')||seen.has(n))return;
      seen.set(n,true);
      jobs.push(readSheet(n).then(function(raw){install(n,raw);}).catch(function(){setTimeout(function(){seen.delete(n);},1500);}));
    });
    Promise.all(jobs).then(function(){
      recolor();
      // Functional fallback for a broken utility layer: restore horizontal rails,
      // without replacing the page, its posters, navigation or other markup.
      if(!layerOK&&!document.getElementById('mondrive-cat-rails')){
        var st=document.createElement('style');
        st.id='mondrive-cat-rails';st.setAttribute('data-mondrive-cat-compat','1');
        st.textContent='.rail.grid.grid-flow-col{display:grid!important;grid-auto-flow:column!important;grid-auto-columns:max-content!important;overflow-x:auto!important;overflow-y:hidden!important;max-width:100%;-webkit-overflow-scrolling:touch}';
        document.head.appendChild(st);
      }
      busy=false;if(pending){pending=false;schedule();}
    }).catch(function(){busy=false;});
  }
  function schedule(){clearTimeout(timer);timer=setTimeout(scan,100);}
  scan();setTimeout(scan,1800);setTimeout(scan,5000);
  if(window.MutationObserver){
    new MutationObserver(function(mutations){
      if(mutations.some(function(m){return Array.prototype.some.call(m.addedNodes,function(n){return n.nodeType===1&&!n.hasAttribute('data-mondrive-cat-compat')&&(n.tagName==='LINK'||n.tagName==='STYLE');});}))schedule();
    }).observe(document.head,{childList:true,subtree:true});
    new MutationObserver(function(){recolor();}).observe(document.documentElement,{attributes:true,attributeFilter:['class','data-theme','data-color']});
  }
})();
