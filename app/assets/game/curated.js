/* MonDrive: an eight-title local library. No ROM downloads or bundled commercial game data. */
(function (root) {
  'use strict';
  var titles = [
    {id:'umk3', gameID:8801, name:'Ultimate Mortal Kombat 3', core:'snes', platform:'SNES', badge:'UMK3', color:'#a45a38', genre:'Fighting'},
    {id:'tekken3', gameID:8802, name:'Tekken 3', core:'psx', platform:'PS1', badge:'T3', color:'#864849', genre:'Fighting'},
    {id:'crash3', gameID:8803, name:'Crash Bandicoot 3', core:'psx', platform:'PS1', badge:'CB3', color:'#ae7134', genre:'Platform'},
    {id:'metalslugx', gameID:8804, name:'Metal Slug X', core:'psx', platform:'PS1', badge:'MSX', color:'#66774c', genre:'Action'},
    {id:'roadrash', gameID:8805, name:'Road Rash', core:'segaMD', platform:'SEGA', badge:'RR', color:'#466788', genre:'Racing'},
    {id:'sonic2', gameID:8806, name:'Sonic the Hedgehog 2', core:'segaMD', platform:'SEGA', badge:'S2', color:'#375ca2', genre:'Platform'},
    {id:'streetsofrage2', gameID:8807, name:'Streets of Rage 2', core:'segaMD', platform:'SEGA', badge:'SR2', color:'#7d475c', genre:'Action'},
    {id:'contrahardcorps', gameID:8808, name:'Contra: Hard Corps', core:'segaMD', platform:'SEGA', badge:'CHC', color:'#49736d', genre:'Action'}
  ];
  var formats = {
    snes: ['sfc','smc','zip','7z'],
    psx: ['chd','pbp','iso','bin','zip','7z'],
    segaMD: ['md','gen','bin','smd','zip','7z']
  };
  function find(id) {
    for (var i=0;i<titles.length;i++) if (titles[i].id===id) return titles[i];
    return null;
  }
  function key(id) { return 'curated:' + id; }
  function validFile(game, file) {
    if (!game || !file || !(file.size>0) || typeof file.name!=='string') return false;
    var ext=file.name.split('.').pop().toLowerCase();
    return formats[game.core].indexOf(ext)>=0;
  }
  function openDB() {
    return new Promise(function(resolve,reject) {
      try {
        var request=indexedDB.open('mondrive-retro',1);
        request.onupgradeneeded=function(){if(!request.result.objectStoreNames.contains('roms'))request.result.createObjectStore('roms',{keyPath:'id'});};
        request.onsuccess=function(){resolve(request.result);};
        request.onerror=function(){reject(request.error);};
        request.onblocked=function(){reject(new Error('Storage busy'));};
      } catch(error) {reject(error);}
    });
  }
  function read(db,id) {
    return new Promise(function(resolve,reject){
      try {
        var request=db.transaction('roms','readonly').objectStore('roms').get(id);
        request.onsuccess=function(){resolve(request.result||null);};
        request.onerror=function(){reject(request.error);};
      } catch(e){reject(e);}
    });
  }
  function write(db,record) {
    return new Promise(function(resolve,reject){
      try {
        var tx=db.transaction('roms','readwrite');
        tx.objectStore('roms').put(record);
        tx.oncomplete=function(){resolve(record);};
        tx.onerror=tx.onabort=function(){reject(tx.error||new Error('Storage error'));};
      } catch(e){reject(e);}
    });
  }
  function record(game,file) {
    return {id:key(game.id),gameId:game.id,core:game.core,name:game.name,file:file};
  }
  function validRecord(game,r) {
    return !!(r && r.id===key(game.id) && r.gameId===game.id && r.core===game.core && validFile(game,r.file));
  }
  root.MonDriveGames={titles:titles,formats:formats,find:find,key:key,validFile:validFile,validRecord:validRecord,openDB:openDB,read:read,write:write,record:record,biosKey:'curated:psx-bios'};
})(window);
