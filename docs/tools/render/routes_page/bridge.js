
window.StarViewRoutes = {
  prefs(){ return JSON.stringify(window.__prefs || {}) },
  savePrefs(j){ window.__saved = j },
  tabletPieces(){ return JSON.stringify({pieces: [
    {key:"lanes", label:"Path, lanes and edges", group:"Road", on:true}, {key:"lane_lines", label:"Lane lines", group:"Road", on:true},
    {key:"leads", label:"Lead markers", group:"Road", on:true}, {key:"cars", label:"Surrounding cars", group:"Road", on:true},
    {key:"alerts", label:"Alerts", group:"Road", on:true},
    {key:"speed", label:"Speed", group:"Widgets", on:true}, {key:"maxCard", label:"Set speed", group:"Widgets", on:true},
    {key:"speedSign", label:"Speed limit sign", group:"Widgets", on:true}, {key:"wheel", label:"Steering wheel", group:"Widgets", on:true},
    {key:"navCard", label:"Navigation - turn card", group:"Widgets", on:true}, {key:"confidence", label:"Model confidence", group:"Widgets", on:false},
    {key:"wipers", label:"Wipers", group:"Widgets", on:false}, {key:"border", label:"Border", group:"Widgets", on:true}]}) },
  request(id, json){ const a = JSON.parse(json); setTimeout(() => sv.done(id, a.op === "pieces" ? {ok:true, profile:"compact", pieces:[
    {key:"path",label:"Path",group:"Road",on:true},{key:"lane_lines",label:"Lane lines and road edges",group:"Road",on:true},
    {key:"markers",label:"Lead car and stop markers",group:"Road",on:true},{key:"alerts",label:"Alerts",group:"Road",on:true},
    {key:"border",label:"Border",group:"Road",on:true},{key:"current_speed",label:"Current speed",group:"Screen",on:true},
    {key:"set_speed",label:"Set speed",group:"Screen",on:true},{key:"speed_limit",label:"Speed limit",group:"Screen",on:true},
    {key:"wheel",label:"Steering wheel",group:"Screen",on:true},{key:"clock",label:"Clock",group:"Screen",on:false},
    {key:"pip_left",label:"Adj Spot Camera",group:"Screen",on:false}]} : {ok:true}), 30) },
  tablet(json){ window.__tablet = (window.__tablet||[]).concat([json]); return JSON.stringify({aspect: 1472/920}) },
  tabletStatus(){ return JSON.stringify({active:true, t:23, dur:1320, paused:false, speed:1, loading:false}) },
  job(){ return "null" }, exportTablet(){ return '{"ok":true}' }, close(){}, cancelJob(){},
}
