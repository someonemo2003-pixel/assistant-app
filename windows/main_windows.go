package main

import (
	"encoding/json"
	"fmt"
	"io"
	"os"
	"strings"
	"time"

	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/svc"
	"golang.org/x/sys/windows/svc/mgr"
)

// nova.exe              install (first time), or show the status
// nova.exe status       the status
// nova.exe uninstall    ask for the protection to come off (it does, 72 hours later)
// nova.exe cancel-uninstall
// nova.exe version
func main() {
	if is, err := svc.IsWindowsService(); err == nil && is {
		runService()
		return
	}
	cmd := ""
	if len(os.Args) > 1 {
		cmd = strings.ToLower(strings.TrimLeft(os.Args[1], "-/"))
	}
	switch cmd {
	case "version":
		box("نوفا", "Nova Guard "+version)
	case "status":
		showStatus()
	case "uninstall", "cancel-uninstall":
		if !elevated() {
			relaunchElevated()
			return
		}
		sendControl(cmd)
	default:
		if installed() {
			showStatus()
			return
		}
		if !elevated() {
			relaunchElevated()
			return
		}
		install()
	}
}

// ---------- install ----------

func installed() bool {
	m, err := windows.OpenSCManager(nil, nil, windows.SC_MANAGER_CONNECT)
	if err != nil {
		return false
	}
	defer windows.CloseServiceHandle(m)
	name, _ := windows.UTF16PtrFromString(serviceName)
	s, err := windows.OpenService(m, name, windows.SERVICE_QUERY_STATUS)
	if err != nil {
		return false
	}
	windows.CloseServiceHandle(s)
	return true
}

func install() {
	fail := func(step string, err error) { box("نوفا", "التسطيب وقف عند "+step+":\n"+err.Error()) }
	if err := os.MkdirAll(programDir, 0755); err != nil {
		fail("فولدر البرنامج", err)
		return
	}
	if err := os.MkdirAll(dataDir, 0755); err != nil {
		fail("فولدر البيانات", err)
		return
	}
	self, err := os.Executable()
	if err != nil {
		fail("مكان البرنامج", err)
		return
	}
	if !strings.EqualFold(self, exePath) {
		if err := copyFile(self, exePath); err != nil {
			fail("نسخ البرنامج", err)
			return
		}
	}
	if err := seedExtension(); err != nil {
		fail("إضافة Edge", err)
		return
	}
	m, err := mgr.Connect()
	if err != nil {
		fail("الخدمات", err)
		return
	}
	defer m.Disconnect()
	s, err := m.CreateService(serviceName, exePath, mgr.Config{
		DisplayName: serviceDisplayName,
		Description: serviceDescription,
		StartType:   mgr.StartAutomatic,
	})
	if err != nil {
		fail("إنشاء الخدمة", err)
		return
	}
	defer s.Close()
	s.SetRecoveryActions([]mgr.RecoveryAction{
		{Type: mgr.ServiceRestart, Delay: 5 * time.Second},
		{Type: mgr.ServiceRestart, Delay: 5 * time.Second},
		{Type: mgr.ServiceRestart, Delay: 30 * time.Second},
	}, 600)
	s.SetRecoveryActionsOnNonCrashFailures(true)
	if err := s.Start(); err != nil {
		fail("تشغيل الخدمة", err)
		return
	}
	box("نوفا اتسطّب ✅", "الحماية شغالة دلوقتي وبتتحدّث لوحدها:\n"+
		"• قايمة الحظر المشتركة في ملف hosts وفي Edge وChrome وFirefox\n"+
		"• DNS العيلة على كل كروت النت، والـ DNS الآمن في المتصفحات مقفول\n"+
		"• نوفا بيرجّع أي تغيير كل دقيقة، وبيحدّث نفسه من GitHub\n\n"+
		"آخر خطوة، إضافة نوفا في Edge (من غيرها Edge مش هيفتح غير صفحاته):\n"+
		"1. افتح Edge واكتب edge://extensions\n"+
		"2. شغّل Developer mode\n"+
		"3. اضغط Load unpacked واختار الفولدر ده:\n"+edgeDir+"\n"+
		"اعمل كده في كل بروفايل في Edge.")
}

func copyFile(from, to string) error {
	in, err := os.Open(from)
	if err != nil {
		return err
	}
	defer in.Close()
	out, err := os.Create(to)
	if err != nil {
		return err
	}
	if _, err := io.Copy(out, in); err != nil {
		out.Close()
		return err
	}
	return out.Close()
}

// ---------- status ----------

func showStatus() {
	b, err := os.ReadFile(dataFile("status.json"))
	var st Status
	if err != nil || json.Unmarshal(b, &st) != nil {
		box("نوفا", "نوفا متسطّب بس لسه مكتبش حالته. جرّب كمان دقيقة.")
		return
	}
	var l []string
	l = append(l, "Nova Guard "+st.Version)
	if age := time.Since(time.Unix(st.At, 0)); age > 3*time.Minute {
		l = append(l, fmt.Sprintf("⚠️ آخر مرة اشتغل من %d دقيقة", int(age.Minutes())))
	}
	l = append(l, fmt.Sprintf("🚫 قايمة الحظر %s: %d موقع", st.BlocklistVersion, st.Sites))
	l = append(l, "📄 ملف hosts: "+yesNo(st.HostsOK))
	l = append(l, "🌐 DNS: "+st.DNS)
	l = append(l, "🧩 إضافة Edge "+st.ExtensionVersion+":")
	if len(st.EdgeProfiles) == 0 {
		l = append(l, "   (مفيش بروفايلات Edge لسه)")
	}
	for _, p := range st.EdgeProfiles {
		l = append(l, "   "+p)
	}
	if st.EdgeLocked {
		l = append(l, "🔒 Edge مقفول لحد ما الإضافة تشتغل في كل البروفايلات ("+edgeDir+")")
	}
	if st.UninstallAt > 0 {
		l = append(l, "⏳ الحماية هتتشال "+time.Unix(st.UninstallAt, 0).Format("2006-01-02 15:04"))
	}
	for _, e := range st.Errors {
		l = append(l, "⚠️ "+e)
	}
	box("نوفا", strings.Join(l, "\n"))
}

func yesNo(b bool) string {
	if b {
		return "تمام"
	}
	return "فيه مشكلة"
}

// ---------- uninstall request ----------

func sendControl(cmd string) {
	code := uint32(ctlRequestUninstall)
	if cmd == "cancel-uninstall" {
		code = ctlCancelUninstall
	}
	m, err := windows.OpenSCManager(nil, nil, windows.SC_MANAGER_CONNECT)
	if err != nil {
		box("نوفا", err.Error())
		return
	}
	defer windows.CloseServiceHandle(m)
	name, _ := windows.UTF16PtrFromString(serviceName)
	s, err := windows.OpenService(m, name, windows.SERVICE_USER_DEFINED_CONTROL)
	if err != nil {
		box("نوفا", "نوفا مش متسطّب، أو مش قادر أوصله: "+err.Error())
		return
	}
	defer windows.CloseServiceHandle(s)
	var st windows.SERVICE_STATUS
	if err := windows.ControlService(s, code, &st); err != nil {
		box("نوفا", err.Error())
		return
	}
	time.Sleep(2 * time.Second)
	if code == ctlCancelUninstall {
		box("نوفا", "تمام، الحماية فاضلة زي ما هي.")
		return
	}
	at := time.Now().Add(uninstallDelayHours * time.Hour)
	if b, err := os.ReadFile(dataFile("status.json")); err == nil {
		var x Status
		if json.Unmarshal(b, &x) == nil && x.UninstallAt > 0 {
			at = time.Unix(x.UninstallAt, 0)
		}
	}
	box("نوفا", fmt.Sprintf("الحماية هتتشال بعد %d ساعة (%s)، ولحد ساعتها كل حاجة شغالة زي ما هي.\n\nلو غيّرت رأيك:\nnova.exe cancel-uninstall",
		uninstallDelayHours, at.Format("2006-01-02 15:04")))
}

// ---------- Windows helpers ----------

func elevated() bool { return windows.GetCurrentProcessToken().IsElevated() }

func relaunchElevated() {
	exe, _ := os.Executable()
	verb, _ := windows.UTF16PtrFromString("runas")
	file, _ := windows.UTF16PtrFromString(exe)
	args, _ := windows.UTF16PtrFromString(strings.Join(os.Args[1:], " "))
	if err := windows.ShellExecute(0, verb, file, args, nil, windows.SW_NORMAL); err != nil {
		box("نوفا", "نوفا محتاج صلاحية الأدمن عشان يتسطّب.")
	}
}

func box(title, text string) {
	t, _ := windows.UTF16PtrFromString(title)
	m, _ := windows.UTF16PtrFromString(text)
	windows.MessageBox(0, m, t, windows.MB_OK|windows.MB_ICONINFORMATION|0x00100000|0x00080000) // RTL reading, right-aligned
}
