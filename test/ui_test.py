"""Runs the remote's screen in Chromium with a stand-in for the phone side, and checks what it asks the phone to do."""
import json, pathlib, sys
PAGE = (pathlib.Path(__file__).resolve().parent.parent / "assets" / "index.html").as_uri()
from playwright.sync_api import sync_playwright
def app(id, name, c, ink, *p, **k): return dict(dict(id=id, name=name, color=c, ink=ink, packages=list(p), picked=False, fromIcon=False), **k)
W, D = "#FFFFFF", "#161B26"
APPS = [app("stremio","Stremio","#6C4BD8",W,"com.stremio"), app("netflix","Netflix","#B4232C",W,"com.netflix.ninja"), app("youtube","YouTube","#EDEFF3",D,"com.google.android.youtube.tv"),
        app("disney","Disney+","#1D4FA8",W,"com.disney.disneyplus"), app("prime","Prime Video","#1C7FA6",W,"com.amazon.amazonvideo"), app("spotify","Spotify","#2C8C57",W,"com.spotify")]
MORE = [app("hbomax","HBO Max","#4A3A78",W,"com.wbd.stream"), app("plex","Plex","#E0A526",D,"com.plexapp"), app("kodi","Kodi","#2E86AB",W,"org.xbmc.kodi")]
def st(**k):
    d = dict(status="READY", tv="Living room TV", opening="", apps=APPS, more=MORE, on=True, app="com.google.android.apps.tv.launcherx", appLabel="", appIsReal=False, volume=30, muted=False, tile="ask", fullList=False, tvStamp=1, version="1.9"); d.update(k); return d
# "pointer" counts the milliseconds a key was down, which is how far an on-screen pointer moves. How 3 is down and up at once.
MOCK = """window.calls=[];window.pointer=0;window.since=0;window.Native=new Proxy({},{get:(t,n)=>(...a)=>{calls.push([n,...a]);
if(n==='key'&&a[1]===1)since=performance.now();if(n==='key'&&a[1]===2&&since){pointer+=performance.now()-since;since=0}
if(n==='tvApps')return window.tvList||'[]'}});"""
fails = 0
import base64, io
from PIL import Image, ImageDraw
_i = Image.new("RGB", (96, 96), "#57708F"); ImageDraw.Draw(_i).ellipse((22, 22, 74, 74), fill="#F1F4F9"); _b = io.BytesIO(); _i.save(_b, "PNG"); ICON = base64.b64encode(_b.getvalue()).decode()
def ok(what, cond, extra=""):
    global fails
    print(("  ok   " if cond else "  FAIL ") + what, "" if cond else extra); fails += not cond
with sync_playwright() as p:
    b = p.chromium.launch()
    for (w, h) in ((360, 640), (393, 780), (412, 870)):
        pg = b.new_page(viewport=dict(width=w, height=h), device_scale_factor=2, has_touch=True, is_mobile=True)
        errs = []; pg.on("pageerror", lambda e: errs.append(str(e)))
        pg.add_init_script(MOCK); pg.goto(PAGE)
        calls = lambda: pg.evaluate("calls.splice(0)")
        rend = lambda **k: pg.evaluate("s=>render(s)", st(**k))
        shot = lambda n: pg.screenshot(path=f"/tmp/ui_{w}_{n}.png")
        pg.wait_for_timeout(150)
        ok(f"{w}: page reports ready", ["ready"] in calls())
        rend(status="NO_TV"); ok("no TV opens setup and searches", ["search", True] in calls() and pg.is_visible("#stepPick"))
        pg.evaluate("found({name:'Living room TV',host:'192.168.1.20'});found({name:'Living room TV',host:'192.168.1.20'});found({name:'Bedroom',host:'192.168.1.31'})")
        ok("TVs are listed once", pg.locator(".pick").count() == 2); shot("1pick")
        pg.click(".pick >> nth=0"); ok("choosing a TV asks for a code", ["pair", "192.168.1.20"] in calls() and pg.is_visible("#stepWait"))
        pg.evaluate("codeShown(null)"); pg.type("#code", "a1b2cz"); ok("letters that cannot be in a code are pointed out", "A to F" in pg.inner_text("#codeErr") and not [c for c in calls() if c[0] == "code"])
        pg.fill("#code", ""); pg.type("#code", "a1b2c3"); ok("code is sent when complete", ["code", "192.168.1.20", "Living room TV", "A1B2C3"] in calls())
        pg.evaluate("codeChecked('That code does not match. Check the TV and type it again.')"); shot("2code")
        pg.fill("#code", ""); pg.type("#code", "A1B2C4"); pg.evaluate("codeChecked(null)")
        ok("pairing leads to the remote", pg.is_visible("#remote")); calls()
        rend(); shot("3remote")
        fits = pg.evaluate("document.documentElement.scrollHeight<=innerHeight"); print("       fits without scrolling:", fits)
        pg.tap("text=Stremio"); ok("one tap opens Stremio", ["open", "stremio"] in calls())
        rend(opening="stremio"); shot("4opening"); rend(app="com.stremio.one", appIsReal=True, appLabel="Stremio")
        ok("open app is marked", pg.locator(".app.now").inner_text() == "Stremio" and pg.inner_text("#tvState") == "Showing Stremio"); shot("5now")
        bx = pg.locator("[data-key='22']").bounding_box(); x, y = bx["x"] + bx["width"] * .5, bx["y"] + bx["height"] * .5; calls()
        d = pg.locator(".dial").bounding_box(); cx, cy, r = d["x"] + d["width"]/2, d["y"] + d["height"]/2, d["width"]/2 * .72 / 1.0
        rr = pg.evaluate("document.querySelector('.dial').offsetWidth/2") * .8
        keys = lambda: [x for x in calls() if x[0] == "key"]
        for name, dx, dy, code in (("up", 0, -rr, 19), ("right", rr, 0, 22), ("down", 0, rr, 20), ("left", -rr, 0, 21)):
            pg.mouse.click(cx + dx, cy + dy, delay=60); c = keys(); ok(f"{name} goes down and comes up once", c == [["key", code, 1], ["key", code, 2]], str(c))
        pg.mouse.click(cx, cy); c = keys(); ok("OK sends key 23 once", c == [["key", 23, 3]], str(c))
        pg.mouse.move(cx, cy); pg.mouse.down(); pg.wait_for_timeout(600); pg.mouse.up(); c = keys(); ok("holding OK is a long press", c == [["key", 23, 1], ["key", 23, 2]], str(c))
        # A pointer on the TV (Downloader, TV Bro) moves for as long as the key is down.
        pg.evaluate("pointer=0"); pg.mouse.move(cx, cy + rr); pg.mouse.down(); pg.wait_for_timeout(800); pg.mouse.up(); c = keys(); pg.wait_for_timeout(300)
        ok("holding an arrow moves a pointer on the TV", 700 <= pg.evaluate("pointer") <= 1100, str(pg.evaluate("pointer"))); ok("and holds the key, then lets go", c == [["key", 20, 1], ["key", 20, 2]] and not calls(), str(c))
        pg.mouse.down(); pg.evaluate("window.dispatchEvent(new Event('blur'))"); c = keys(); pg.mouse.up(); ok("leaving the app lets go of the arrow, once", c == [["key", 20, 1], ["key", 20, 2]] and not keys(), str(c))
        pg.mouse.down(); rend(status="NO_TV"); pg.mouse.up(); c = keys(); ok("so does the remote going away under the finger", c == [["key", 20, 1], ["key", 20, 2]], str(c)); pg.evaluate("choosing=false"); rend(app="com.stremio.one", appIsReal=True, appLabel="Stremio"); calls()
        v = pg.locator("[data-key='24']").bounding_box(); pg.mouse.move(v["x"] + v["width"] / 2, v["y"] + v["height"] / 2); pg.mouse.down(); pg.wait_for_timeout(800); pg.mouse.up(); c = keys(); pg.wait_for_timeout(300); ok("holding volume repeats, then stops", 3 <= len(c) <= 6 and all(x == ["key", 24, 3] for x in c) and not calls(), str(c))
        pg.locator("[data-key='3']").evaluate("e=>e.click()"); ok("screen-reader click works", ["key", 3, 3] in calls())
        TV = [dict(package="com.stremio.one", name="Stremio", icon=ICON, id="stremio"), dict(package="org.smarttube.beta", name="SmartTube beta", icon=ICON, id="org.smarttube.beta"), dict(package="gr.ert.tv", name="ΕΡΤFLIX", icon=ICON, id="gr.ert.tv")]
        seen = lambda l: pg.evaluate("l=>{window.tvList=JSON.stringify(l)}", l)
        seen([dict(package="org.example.radio", name="", id="org.example.radio")])
        rend(); pg.click(".app.edit"); ok("apps the TV has shown are listed", "Example" in pg.inner_text("#tvList") or "Radio" in pg.inner_text("#tvList")); shot("6edit")
        ok("version is shown", pg.inner_text("#version") == "Tap Remote 1.9")
        calls(); pg.click("#tileGo"); ok("tile can be asked for", ["addTile"] in calls())
        pg.evaluate("tileByHand()"); ok("otherwise it explains how", pg.is_visible("#tileHand") and not pg.is_visible("#tileAsk")); pg.evaluate("noAsking=false")
        rend(tile="added"); ok("section goes away once added", not pg.is_visible("#tile"))
        calls(); pg.click("#listGo"); ok("asks the TV for the list", ["readApps"] in calls() and pg.inner_text("#listGo") == "Asking")
        pg.evaluate("listed(-1,null)"); ok("not on the TV: explains and offers the file", pg.is_visible("#helpShade") and ["serve"] in calls())
        pg.evaluate("servingAt('http://192.168.1.23:8123/tv.apk')"); shot("9help")
        pg.click("#helpType"); ok("types the address on the TV", ["type", "http://192.168.1.23:8123/tv.apk"] in calls())
        pg.click("#helpStore"); ok("shows Downloader in the TV's store", ["showDownloader"] in calls())
        pg.evaluate("sent(true)"); ok("says when the TV has it", "has the file" in pg.inner_text("#helpState"))
        pg.evaluate("resumed()"); ok("offers it again after switching apps", ["serve"] in calls())
        pg.click("#helpRead"); seen(TV); rend(tile="added", tvStamp=2, fullList=True, more=MORE); pg.evaluate("listed(3,null)")
        ok("full list appears, without the apps that have a button", not pg.is_visible("#helpShade") and pg.locator("#tvList .row").count() == 2 and "Stremio" not in pg.inner_text("#tvList") and "Found 3" in pg.inner_text("#toast"))
        pg.evaluate("document.querySelector('#toast').hidden=true"); pg.evaluate("document.querySelector('#editShade .sheet').scrollTop=250"); shot("9list")
        calls(); top = pg.locator("#tvList .row >> nth=1").bounding_box()["y"]; pg.click("[aria-label='Add SmartTube beta']"); ok("one tap adds it", calls().count(["addTvApp", "org.smarttube.beta", "SmartTube beta"]) == 1)
        smart = APPS + [app("org.smarttube.beta","SmartTube beta","#8A3F6B",W,"org.smarttube.beta")]; rend(apps=smart, tile="added", tvStamp=2, fullList=True)
        ok("and it leaves the list", pg.locator("#tvList b").all_inner_texts() == ["ΕΡΤFLIX"] and "SmartTube beta" in pg.inner_text("#editList")); first = pg.locator("#tvList .row >> nth=0").bounding_box()["y"]; ok("the next app moves up under the finger", abs(first - (top - 54)) < 2, f"{first} {top}")
        pg.click("#tvList b >> text=ΕΡΤFLIX"); ok("a tap on the name works too", ["addTvApp", "gr.ert.tv", "ΕΡΤFLIX"] in calls()); rend(apps=smart + [app("gr.ert.tv","ΕΡΤFLIX","#00A0DC",D,"gr.ert.tv")], tile="added", tvStamp=2, fullList=True); ok("empty list says why", "Every app on the TV" in pg.inner_text("#listNote") and pg.locator("#tvList .row").count() == 0)
        calls(); pg.click("[aria-label='Remove SmartTube beta']"); ok("removing a button", "org.smarttube.beta" not in calls()[-1][1]); rend(tile="added", tvStamp=2, fullList=True); ok("brings the app back", "SmartTube beta" in pg.inner_text("#tvList"))
        yt = [app("youtube","YouTube","#EDEFF3",D,"com.google.android.youtube.tv","org.smarttube"), app("org.smarttube.beta","SmartTube beta","#8A3F6B",W,"org.smarttube.beta")]
        rend(apps=yt, app="org.smarttube.beta", appIsReal=True, tile="added"); ok("only the exact button lights up", pg.locator(".app.now").all_inner_texts() == ["SmartTube beta"])
        rend(apps=yt[:1], app="org.smarttube.beta", appIsReal=True, tile="added"); ok("or the one that opens it", pg.locator(".app.now").all_inner_texts() == ["YouTube"])
        rend(tile="added")
        calls(); pg.click("[aria-label='Color of Stremio']"); ok("tapping a color opens the picker", pg.is_visible("#colorShade") and pg.inner_text("#colorShow") == "Stremio" and pg.is_disabled("#colorAuto")); shot("10color")
        pg.click("[aria-label='Color #D9822B']"); ok("a ready-made color is saved", ["color", "stremio", "#D9822B"] in calls())
        pg.evaluate("e=>{let h=document.querySelector('#hue');h.value=120;h.dispatchEvent(new Event('input'));h.dispatchEvent(new Event('change'))}"); c = calls(); ok("the slider makes its own color", len(c) == 1 and c[0][:2] == ["color", "stremio"] and int(c[0][2][3:5], 16) > int(c[0][2][1:3], 16), str(c))
        own = [app("stremio","Stremio","#D9822B",D,"com.stremio",picked=True,fromIcon=True)] + APPS[1:]
        rend(apps=own, tile="added"); ok("then the icon's color is offered", pg.is_enabled("#colorAuto")); pg.click("#colorAuto"); ok("and asked for", ["color", "stremio", ""] in calls())
        rend(apps=[app("stremio","Stremio","#7B5BF5",W,"com.stremio",fromIcon=True)] + APPS[1:], tile="added"); ok("the sheet follows", "icon" in pg.inner_text("#colorAuto") and "123, 91, 245" in pg.evaluate("getComputedStyle(document.querySelector('#colorShow')).backgroundColor"))
        ok("back closes only the picker", pg.evaluate("goBack()") and not pg.is_visible("#colorShade") and pg.is_visible("#editShade")); rend(tile="added")
        pg.fill("#handWhat", "hello there"); ok("nonsense is explained", "Play Store link" in pg.inner_text("#handErr") and not pg.is_visible("#handLine"))
        pg.fill("#handWhat", "https://play.google.com/store/apps/details?hl=el&id=org.xbmc.kodi&gl=GR"); ok("Play Store link is understood", pg.input_value("#handName") == "Xbmc"); pg.fill("#handName", "Kodi"); pg.locator("#handGo").scroll_into_view_if_needed(); shot("11hand"); calls(); pg.click("#handGo"); ok("and added", ["addByHand", "org.xbmc.kodi", "Kodi"] in calls() and pg.input_value("#handWhat") == ""); pg.evaluate("document.querySelector('#toast').hidden=true")
        pg.evaluate("""shared({text:'Check out "VLC for Android" https://play.google.com/store/apps/details?id=org.videolan.vlc',title:''})"""); ok("sharing from the Play Store fills it in", pg.input_value("#handName") == "VLC for Android" and pg.is_visible("#handGo")); pg.click("#handGo"); ok("one tap adds it", ["addByHand", "org.videolan.vlc", "VLC for Android"] in calls()); pg.evaluate("document.querySelector('#toast').hidden=true")
        pg.fill("#handWhat", "kodi://home"); pg.click("#handGo"); ok("app links work too", ["addByHand", "kodi://home", "Kodi"] in calls()); pg.evaluate("document.querySelector('#toast').hidden=true"); pg.evaluate("document.querySelector('#editShade .sheet').scrollTop=0")
        pg.click("[aria-label='Move Netflix up']"); c = calls(); ok("reordering", c and json.loads(c[-1][1])[:2] == ["netflix", "stremio"], str(c))
        pg.click("[aria-label='Remove Spotify']"); ok("removing", "spotify" not in calls()[-1][1])
        pg.click("[aria-label='Put Stremio on the home screen']"); ok("home-screen icon", ["pin", "stremio"] in calls())
        ok("back closes the sheet, then leaves", pg.evaluate("[goBack(),goBack()]") == [True, False])
        rend(); calls(); box = lambda t="", id=7, **k: dict(dict(id=id, text=t, hint="Search films", secret=False), **k)
        rend(box=box("cat")); ok("typing opens with the TV's keyboard, text included", pg.is_visible("#typeBar") and pg.input_value("#text") == "cat" and ["keyboard"] in calls() and pg.evaluate("document.activeElement.id") == "text" and pg.inner_text("#typeHint") == "Search films" and not pg.is_visible("#textGo"))
        pg.set_viewport_size(dict(width=w, height=h - 300)); shot("7live"); ok("the arrows stay in reach above the bar", pg.evaluate("document.querySelector('.dial').getBoundingClientRect().bottom <= document.querySelector('#typeBar').getBoundingClientRect().top + 1") or h < 700, pg.evaluate("[document.querySelector('.dial').getBoundingClientRect().bottom,document.querySelector('#typeBar').getBoundingClientRect().top]+''")); pg.set_viewport_size(dict(width=w, height=h))
        pg.keyboard.press("End"); pg.keyboard.type("s"); pg.keyboard.press("Backspace"); pg.keyboard.type("ch"); c = [x for x in calls() if x[0] == "write"]; ok("every change goes to the TV", c == [["write", "cats"], ["write", "cat"], ["write", "catc"], ["write", "catch"]], str(c))
        rend(box=box("cats")); pg.wait_for_timeout(50); ok("late news from the TV does not disturb typing", pg.input_value("#text") == "catch"); pg.wait_for_timeout(1700); ok("but the TV has the last word", pg.input_value("#text") == "cats"); rend(box=box("catch 22")); pg.wait_for_timeout(60); ok("text picked on the TV shows up", pg.input_value("#text") == "catch 22")
        b2 = pg.locator("[data-key='20']").bounding_box(); pg.touchscreen.tap(b2["x"] + b2["width"] / 2 + 12, b2["y"] + b2["height"] / 2 + 12); ok("an arrow works and leaves the keyboard up", any(x[0] == "key" for x in calls()) and pg.evaluate("document.activeElement.id") == "text")
        pg.focus("#text"); pg.keyboard.press("Enter"); ok("Enter goes to the TV", ["enter"] in calls() and pg.is_visible("#typeBar"))
        rend(); pg.wait_for_timeout(100); rend(box=box("", 8)); pg.wait_for_timeout(500); ok("moving to another box keeps it open", pg.is_visible("#typeBar") and pg.input_value("#text") == "")
        rend(); pg.wait_for_timeout(500); ok("and it closes with the TV's keyboard", not pg.is_visible("#typeBar") and pg.is_visible(".apps"))
        rend(box=box("", 9)); ok("back closes it", pg.is_visible("#typeBar") and pg.evaluate("goBack()") and not pg.is_visible("#typeBar")); rend(box=box("a", 9)); ok("and it stays closed for that box", not pg.is_visible("#typeBar")); rend(); rend(box=box("", 9)); ok("until the box opens again", pg.is_visible("#typeBar")); pg.click("#typeDone"); rend()
        rend(box=box("", 10, secret=True)); ok("passwords are hidden", pg.get_attribute("#text", "type") == "password"); pg.click("#typeDone"); rend(); calls()
        pg.click(".app.edit"); rend(box=box("", 11)); ok("it does not open over another screen", not pg.is_visible("#typeBar")); pg.click("#editDone"); rend(); calls()
        pg.click("#type"); pg.fill("#text", "Παράσιτα"); shot("7type"); ok("Backspace for the TV is there then", pg.is_visible("#typeBack")); ok("without a box nothing goes by itself", not [x for x in calls() if x[0] in ("write", "type")]); pg.click("#textGo"); ok("typing Greek by hand", ["type", "Παράσιτα"] in calls())
        pg.fill("#text", "early"); rend(box=box("", 12)); ok("text typed before the box opened is not lost", pg.input_value("#text") == "early" and ["write", "early"] in calls()); pg.click("#typeDone"); rend()
        rend(status="OFFLINE", on=False, app="", volume=None); shot("8offline"); pg.click("#noticeDo"); ok("try again", ["reconnect"] in calls())
        rend(status="UNPAIRED", on=False, app="", volume=None); pg.click("#noticeDo"); ok("pair again", pg.is_visible("#stepPick")); pg.click("#keep"); ok("can go back", pg.is_visible("#remote"))
        rend(apps=[]); ok("no apps left still offers adding", pg.is_visible("text=Add apps"))
        ok("no script errors", not errs, str(errs)); pg.close()
    b.close()
print("ALL PASSED" if not fails else f"{fails} FAILED")
