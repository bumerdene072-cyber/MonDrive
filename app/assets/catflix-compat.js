// Conservative WebView compatibility: keep all original page styles and dialogs.
// No forced dismissal, CSS disabling, or changes to site content/access controls.
(function () {
  'use strict';
  if (location.protocol !== 'https:' || !/(^|\.)catflix\.mov$/i.test(location.hostname) || window.__mondriveCatflixFit) return;
  var oldRange = !matchMedia('(width >= 0px)').matches;
  var oldLayer = typeof window.CSSLayerBlockRule === 'undefined';
  var oldColor = !(window.CSS && CSS.supports('color','oklch(60% .1 100)'));
  var widthPx = 0, profile = 'adaptive', lastViewport = '', timer, busy = false;
  var installed = new WeakMap();
  var styleMark = 'data-mondrive-cat-safe';
  var languageFix = '#cinecat-language-welcome[open]{position:fixed!important;top:12px!important;right:12px!important;bottom:12px!important;left:12px!important;margin:auto!important;width:auto!important;max-width:420px!important;max-height:calc(100% - 24px)!important;box-sizing:border-box!important;overflow:auto!important;transform:none!important}';
  var railFix = '.rail-wrap{min-width:0;max-width:100%}.rail.grid.grid-flow-col{display:grid!important;grid-auto-flow:column!important;grid-auto-columns:max-content!important;gap:12px;overflow-x:auto!important;overflow-y:hidden!important;max-width:100%;box-sizing:border-box;padding-left:16px;padding-right:16px;-webkit-overflow-scrolling:touch}';

  // Select English only inside the site's dedicated welcome language dialog.
  // Use the site's normal selection handler so it can persist the preference.
  var languageDialog = null, languageChoice = null, languageActionAt = 0,
      languageAttempts = 0, languageConfirmed = false, languageTimer = 0;
  function englishCode(value) {
    return /^en(?:[-_][a-z]{2})?$/i.test(String(value || '').trim());
  }
  function englishLabel(value) {
    return /^(?:english(?:\s*\((?:us|uk|united states|united kingdom)\))?|english[\s·–-]+en|en[\s·–-]+english|en)$/i.test(
      String(value || '').replace(/(?:\uD83C[\uDDE6-\uDDFF]){2}/g, '').replace(/\s+/g, ' ').trim());
  }
  function englishControl(el) {
    return ['data-lang','data-language','data-locale','lang','value'].some(function (a) {
      return englishCode(el.getAttribute(a)) || englishLabel(el.getAttribute(a));
    }) || englishLabel(el.getAttribute('aria-label')) ||
      englishLabel(el.textContent) || englishLabel(el.title);
  }
  function languageUsable(el) {
    return !el.disabled && el.getAttribute('aria-disabled') !== 'true' &&
      !el.hidden && el.getClientRects().length > 0 &&
      getComputedStyle(el).visibility !== 'hidden';
  }
  function selectEnglish() {
    var dialog = document.querySelector('dialog#cinecat-language-welcome[open]');
    if (!dialog) { languageDialog = languageChoice = null; return; }
    if (dialog !== languageDialog) {
      languageDialog = dialog; languageChoice = null; languageAttempts = 0; languageConfirmed = false;
    }
    if (languageChoice) {
      // A select/radio may require a separate confirmation. Only commit the
      // clearly selected English preference within this exact dialog.
      var chosen = languageChoice.tagName === 'SELECT' ?
        (languageChoice.selectedIndex >= 0 && englishControl(languageChoice.options[languageChoice.selectedIndex])) :
        languageChoice.checked || languageChoice.getAttribute('aria-checked') === 'true' ||
        languageChoice.getAttribute('aria-selected') === 'true' ||
        languageChoice.getAttribute('aria-pressed') === 'true' ||
        languageChoice.getAttribute('data-selected') === 'true';
      if (chosen && !languageConfirmed && Date.now() - languageActionAt >= 200 &&
          !dialog.querySelector('input[type="checkbox"],input[type="password"]')) {
        var confirms = Array.prototype.filter.call(dialog.querySelectorAll('button,[role="button"]'), function (b) {
          return b !== languageChoice && languageUsable(b) &&
            /^(?:continue(?: in english)?|confirm(?: language)?|save(?: language)?|apply(?: language)?|done|ok)$/i.test(
              String(b.getAttribute('aria-label') || b.textContent || '').replace(/\s+/g,' ').trim());
        });
        if (confirms.length === 1) { languageConfirmed = true; confirms[0].click(); }
      }
      if (chosen || languageConfirmed || Date.now() - languageActionAt < 1200 || languageAttempts >= 2) return;
      if (!dialog.contains(languageChoice)) languageChoice = null;
      else { languageAttempts++; languageActionAt = Date.now(); languageChoice.click(); queueLanguage(250); return; }
    }
    var selects = dialog.querySelectorAll('select');
    for (var i=0;i<selects.length;i++) {
      var select=selects[i]; if (!languageUsable(select)) continue;
      for (var j=0;j<select.options.length;j++) {
        var option=select.options[j];
        if (option.disabled || !englishControl(option)) continue;
        languageChoice = select; languageAttempts++; languageActionAt=Date.now();
        if (select.selectedIndex !== j) {
          select.selectedIndex=j;
          select.dispatchEvent(new Event('input',{bubbles:true}));
          select.dispatchEvent(new Event('change',{bubbles:true}));
        }
        queueLanguage(250); return;
      }
    }
    var controls=dialog.querySelectorAll('button,[role="button"],input[type="radio"],[role="radio"],[role="option"]');
    for (var k=0;k<controls.length;k++) {
      var control=controls[k];
      if (!languageUsable(control) || !englishControl(control)) continue;
      languageChoice=control; languageAttempts++; languageActionAt=Date.now();
      control.click(); queueLanguage(250); queueLanguage(1500); return;
    }
  }
  function queueLanguage(delay) {
    // A separate timer avoids interfering with the existing viewport/CSS work.
    setTimeout(function () { try { selectEnglish(); } catch (_) {} }, delay);
  }
  [0, 300, 1000, 2500, 5000, 10000, 20000].forEach(queueLanguage);
  if (window.MutationObserver) {
    new MutationObserver(function () {
      if (languageTimer) return;
      languageTimer=setTimeout(function () {
        languageTimer=0;
        try { selectEnglish(); } catch (_) {}
      }, 120);
    }).observe(document.documentElement, {subtree:true,childList:true,attributes:true,
      attributeFilter:['open','aria-checked','aria-selected','aria-pressed','data-selected','disabled']});
  }

  function openDialog() {
    // Preserve the site's own dialogs, including the language selector.
    return !!document.querySelector('dialog[open],[role="dialog"][aria-modal="true"]');
  }
  function fixViewport() {
    if (!(widthPx > 0) || window.__mondriveCatflixPlayerActive) return;
    var normal = profile !== 'phone' || openDialog();
    var width = Math.max(240, Math.round(widthPx / (window.devicePixelRatio || 1)));
    var target = Math.min(width, 420);
    var scale = normal ? 1 : width / target;
    var text = (normal ? 'width=device-width' : 'width=' + target) +
      ', initial-scale=' + scale.toFixed(4) + ', minimum-scale=0.25, maximum-scale=' +
      Math.max(5,scale*3).toFixed(2) + ', user-scalable=yes, viewport-fit=cover';
    if (text === lastViewport) return; // Don't reset a user's pinch on ordinary DOM updates.
    lastViewport = text;
    var meta = document.querySelector('meta[name=viewport]');
    if (!meta) { meta=document.createElement('meta');meta.name='viewport';document.head.appendChild(meta); }
    meta.content=text;
  }
  window.__mondriveCatflixFit = function (physicalWidth, requestedProfile) {
    widthPx=physicalWidth;
    profile=requestedProfile==='phone'?'phone':'adaptive';
    fixViewport();
  };

  window.__mondriveCatflixRestoreViewport = function () { lastViewport = ''; fixViewport(); };

  function addStyle(css, after) {
    if (!css) return;
    var st=document.createElement('style');
    st.setAttribute(styleMark,'1');
    var nonce=(after&&after.nonce)||(document.querySelector('style[nonce]')||{}).nonce;
    if(nonce)st.nonce=nonce;
    if(after && after.media)st.media=after.media;
    st.textContent=css;
    if(after&&after.parentNode)after.parentNode.insertBefore(st,after.nextSibling);
    else document.head.appendChild(st);
    // Keep the originals even if a browser refuses the supplemental style.
    try {if(!st.sheet||!st.sheet.cssRules.length)st.remove();}catch(_){st.remove();}
  }

  function closeBrace(s,start) {
    var d=1,q='';
    for(var i=start+1;i<s.length;i++){
      var c=s[i];
      if(q){if(c==='\\')i++;else if(c===q)q='';}
      else if(c==='"'||c==="'")q=c;
      else if(c==='/'&&s[i+1]==='*'){var j=s.indexOf('*/',i+2);if(j<0)return -1;i=j+1;}
      else if(c==='{')d++;
      else if(c==='}'&&--d===0)return i;
    }
    return -1;
  }
  function legacyRange(s) {
    return s.replace(/\(\s*(width|height|aspect-ratio)\s*(>=|<=|>|<)\s*([\d.]+(?:px|rem|em|vh|vw)?(?:\s*\/\s*[\d.]+)?)\s*\)/gi,
      function(_,p,op,v){if(op.length===1&&/px$/.test(v))v=(parseFloat(v)+(op==='>'?.02:-.02))+'px';
        return '('+(op[0]==='>'?'min-':'max-')+p+':'+v+')';});
  }
  function oklch(_,L,C,H,A){
    L=parseFloat(L)/(L.indexOf('%')>=0?100:1); C=parseFloat(C)/(C.indexOf('%')>=0?250:1);
    H=parseFloat(H)*Math.PI/180;
    var a=C*Math.cos(H),b=C*Math.sin(H),l=Math.pow(L+.3963377774*a+.2158037573*b,3),
      m=Math.pow(L-.1055613458*a-.0638541728*b,3),s=Math.pow(L-.0894841775*a-1.291485548*b,3);
    function ch(x){return Math.round(255*Math.max(0,Math.min(1,x<=.0031308?12.92*x:1.055*Math.pow(x,1/2.4)-.055)));}
    return 'rgba('+ch(4.0767416621*l-3.3077115913*m+.2309699292*s)+','+ch(-1.2684380046*l+2.6097574011*m-.3413193965*s)+','+
      ch(-.0041960863*l-.7034186147*m+1.707614701*s)+','+(A?parseFloat(A)/(A.indexOf('%')>=0?100:1):1)+')';
  }
  // Restore only theme custom properties; never flatten base, utilities, modal or effect layers.
  function themeOnly(raw) {
    var out=[],re=/@layer\s+theme\s*\{/gi,m;
    while((m=re.exec(raw))){
      var end=closeBrace(raw,re.lastIndex-1);if(end<0)break;
      var block=raw.slice(re.lastIndex,end);
      // Select only root-level theme variable declarations (not layout/visibility rules).
      var root=/(:root(?:\s*,\s*:host)?|:host(?:\s*,\s*:root)?)\s*\{([^{}]*)\}/g,r;
      while((r=root.exec(block))){
        var vars=r[2].match(/--[\w-]+\s*:[^;{}]+(?:;|$)/g)||[];
        if(vars.length)out.push(':root{'+vars.join(';')+'}');
      }
      re.lastIndex=end+1;
    }
    var css=out.join('\n');
    if(oldColor)css=css.replace(/oklch\(\s*([-\d.]+%?)\s+([-\d.]+%?)\s+([-\d.]+)(?:deg)?(?:\s*\/\s*([\d.]+%?))?\s*\)/gi,oklch);
    return css;
  }
  // Copy only previously unparseable responsive media blocks from catalogue/layout components.
  // Existing unlayered styles, preference rules, and all dialog styles remain untouched.
  function responsiveOnly(raw) {
    var out=[],re=/@media\s*([^{}]+)\{/gi,m;
    while((m=re.exec(raw))){
      var end=closeBrace(raw,re.lastIndex-1);if(end<0)break;
      var cond=legacyRange(m[1]);
      if(cond!==m[1])out.push('@media '+cond+'{'+raw.slice(re.lastIndex,end)+'}');
      re.lastIndex=end+1;
    }
    return out.join('\n');
  }
  function readLink(n) {
    var u;
    try{u=new URL(n.href,location.href);}catch(_){return Promise.resolve('');}
    if(u.origin!==location.origin||u.protocol!=='https:')return Promise.resolve('');
    var basename=u.pathname.split('/').pop();
    var theme=oldLayer&&/^0\.[\w-]+\.css$/i.test(basename);
    var responsive=oldRange&&/^(?:Rail|MediaCard|LazyMediaCarousel|HomePage|DiscoverContent|Footer)\.[\w-]+\.css$/i.test(basename);
    if(!theme&&!responsive)return Promise.resolve('');
    return fetch(u.href,{credentials:'same-origin'}).then(function(r){if(!r.ok)throw Error('CSS '+r.status);return r.text();})
      .then(function(raw){if(raw.length>2000000)return '';return theme?themeOnly(raw):responsiveOnly(raw);})
      .then(function(css){return css.replace(/url\(\s*(['"]?)([^)'"]+)\1\s*\)/gi,function(m,q,v){
         if(/^(?:data:|blob:|#)/i.test(v.trim()))return m;
         try{return 'url("'+new URL(v.trim(),u.href).href+'")';}catch(_){return m;}
      });});
  }
  function scan() {
    if(busy)return;
    busy=true;
    var jobs=[];
    Array.prototype.forEach.call(document.querySelectorAll('link[rel~="stylesheet"]'),function(n){
      if(installed.has(n))return;installed.set(n,true);
      jobs.push(readLink(n).then(function(css){if(n.isConnected)addStyle(css,n);})
        .catch(function(){setTimeout(function(){installed.delete(n);},2000);}));
    });
    Promise.all(jobs).then(function(){busy=false;},function(){busy=false;});
  }
  function schedule() {clearTimeout(timer);timer=setTimeout(function(){fixViewport();scan();},120);}
  // Only resize the actual language dialog; never hide its backdrop or dismiss it.
  addStyle(languageFix+(oldLayer?railFix:''));
  scan();
  setTimeout(scan,2500);
  setTimeout(scan,6000);
  if(window.MutationObserver){
    new MutationObserver(schedule).observe(document.head,{childList:true,subtree:true});
    new MutationObserver(function(mutations){
      for(var i=0;i<mutations.length;i++){
        var m=mutations[i];
        if(m.type==='attributes' || Array.prototype.some.call(m.addedNodes,function(n){
          return n.nodeType===1&&(n.tagName==='DIALOG'||(n.querySelector&&n.querySelector('dialog,[role="dialog"]')));
        }) || Array.prototype.some.call(m.removedNodes,function(n){
          return n.nodeType===1&&(n.tagName==='DIALOG'||(n.querySelector&&n.querySelector('dialog,[role="dialog"]')));
        })){schedule();break;}
      }
    }).observe(document.documentElement,{childList:true,subtree:true,attributes:true,attributeFilter:['open','aria-modal']});
  }
})();
