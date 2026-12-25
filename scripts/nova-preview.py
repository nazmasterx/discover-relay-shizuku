# Continuation of diagnostics/test.sh's Python UI test, only on a clean emulator.
# No Google text, links, images or UI dumps are printed or uploaded.
def preview_on_emulator():
    google = "com.google.android.googlequicksearchbox"
    if not any(n.get("text") == "Preview Discover" for n in again):
        print("PREVIEW unavailable for this Google version")
        return
    adb("shell","input","swipe","500","480","500","2130","500")
    time.sleep(1)
    top = examine(package, prefix.with_suffix(".top.xml"))
    tap_button(top, "Preview Discover")
    time.sleep(8)

    def observe():
        focused(package)
        # Use the foreground view hierarchy to count visible controls. Do not
        # persist its contents outside this short-lived, signed-out emulator.
        name = "/sdcard/nova-preview-temp.xml"
        for attempt in range(4):
            try:
                adb("shell","rm","-f", name)
                adb("shell","uiautomator","dump",name)
                tree = ET.fromstring(adb("exec-out","cat",name,binary=True))
                break
            except (ET.ParseError,subprocess.SubprocessError):
                time.sleep(.7)
            finally:
                adb("shell","rm","-f",name)
        else:
            print("PREVIEW no stable UI hierarchy")
            return None
        visible = [n for n in tree.iter("node") if n.get("package")==google]
        own = [n for n in tree.iter("node") if n.get("package")==package]
        scrollables = [n for n in visible if n.get("scrollable")=="true"]
        print("PREVIEW checker activity resumed; Google nodes", len(visible),
              "Google scrollable containers", len(scrollables),
              "checker nodes", len(own), "checker saw motion",
              any(n.get("text")=="Moved" for n in own), flush=True)
        if not scrollables:
            return None
        for n in scrollables:
            bounds = [int(v) for v in re.findall(r"-?\d+",n.get("bounds",""))]
            if len(bounds)!=4:
                continue
            x,y,r,b = bounds
            if x<0 or y<0 or r-x<400 or b-y<650:
                continue
            # Compare geometry in memory. A changed layout alone cannot confirm
            # the presence of actual Discover stories.
            geometry = [(s.get("class"),s.get("bounds")) for s in n.iter("node")]
            return ((x+r)//2,y,b,geometry)
        return None
    before_scroll = observe()
    if before_scroll:
        x,y,b,old = before_scroll
        adb("shell","input","swipe",str(x),str(y+(b-y)*3//4),
            str(x),str(y+(b-y)//4),"540")
        time.sleep(2)
        after_scroll = observe()
        print("PREVIEW scroll changed Google layout", bool(after_scroll and old!=after_scroll[3]))
    focused(package)
    adb("shell","input","keyevent","KEYCODE_BACK")
    time.sleep(1.5)
    if adb("shell","pidof",package) != pid:
        raise RuntimeError("Checker process stopped unexpectedly")
    print("PREVIEW original checker process survived Back", flush=True)

preview_on_emulator()
