package main

import (
	"golang.org/x/sys/windows"
)

// Only SYSTEM (this service) can change Nova's files, its service or the hosts file. Administrators can read and
// start, and send the "uninstall" request (a 72-hour cooling-off). This is friction, not a wall: an administrator who
// takes ownership can still get around it, and the service puts back what it can every minute.
const (
	// Service: admins may query, start, read and send user-defined controls (CR); only SYSTEM may stop, change or delete.
	serviceSDDL = "D:P(A;;CCLCSWRPLOCRRC;;;BA)(A;;CCDCLCSWRPWPDTLOCRSDRCWDWO;;;SY)(A;;CCLCSWLOCRRC;;;IU)(A;;CCLCSWLOCRRC;;;SU)(A;;CCLCSWLOCRRC;;;AU)"
	// OW (owner rights) takes away the owner's silent right to rewrite the permissions.
	// Folders: SYSTEM full, administrators and users read & run.
	folderSDDL = "D:P(A;OICI;FA;;;SY)(A;OICI;0x1200a9;;;OW)(A;OICI;0x1200a9;;;BA)(A;OICI;0x1200a9;;;BU)(A;OICI;0x1200a9;;;AC)"
	hostsSDDL  = "D:P(A;;FA;;;SY)(A;;0x1200a9;;;OW)(A;;0x1200a9;;;BA)(A;;0x1200a9;;;WD)(A;;0x1200a9;;;AC)"
	// The service's registry key: SYSTEM full, the rest read.
	regSDDL = "D:P(A;CI;KA;;;SY)(A;CI;KR;;;OW)(A;CI;KR;;;BA)(A;CI;KR;;;BU)"
	// The running process: only SYSTEM may end it (administrators can still with debug rights; the service restarts).
	processSDDL = "D:P(A;;0x1fffff;;;SY)(A;;0x1000;;;BA)(A;;0x1000;;;BU)"

	// What Windows normally has, given back on uninstall.
	folderOpenSDDL = "D:(A;OICI;FA;;;SY)(A;OICI;FA;;;BA)(A;OICI;0x1200a9;;;BU)"
	hostsOpenSDDL  = "D:(A;;FA;;;SY)(A;;FA;;;BA)(A;;0x1200a9;;;BU)(A;;0x1200a9;;;AC)"
	regOpenSDDL    = "D:(A;CI;KA;;;SY)(A;CI;KA;;;BA)(A;CI;KR;;;BU)"
)

func setDACL(name string, typ windows.SE_OBJECT_TYPE, sddl string) error {
	sd, err := windows.SecurityDescriptorFromString(sddl)
	if err != nil {
		return err
	}
	dacl, _, err := sd.DACL()
	if err != nil {
		return err
	}
	return windows.SetNamedSecurityInfo(name, typ, windows.DACL_SECURITY_INFORMATION|windows.PROTECTED_DACL_SECURITY_INFORMATION, nil, nil, dacl, nil)
}

func protectAll() []error {
	var errs []error
	for _, f := range []func() error{
		func() error { return setDACL(serviceName, windows.SE_SERVICE, serviceSDDL) },
		func() error {
			return setDACL(`MACHINE\SYSTEM\CurrentControlSet\Services\`+serviceName, windows.SE_REGISTRY_KEY, regSDDL)
		},
		func() error { return setDACL(programDir, windows.SE_FILE_OBJECT, folderSDDL) },
		func() error { return setDACL(dataDir, windows.SE_FILE_OBJECT, folderSDDL) },
		func() error { return setDACL(hostsPath, windows.SE_FILE_OBJECT, hostsSDDL) },
		protectProcess,
	} {
		if err := f(); err != nil {
			errs = append(errs, err)
		}
	}
	return errs
}

func protectProcess() error {
	sd, err := windows.SecurityDescriptorFromString(processSDDL)
	if err != nil {
		return err
	}
	dacl, _, err := sd.DACL()
	if err != nil {
		return err
	}
	return windows.SetSecurityInfo(windows.CurrentProcess(), windows.SE_KERNEL_OBJECT, windows.DACL_SECURITY_INFORMATION, nil, nil, dacl, nil)
}

func unprotectAll() {
	setDACL(hostsPath, windows.SE_FILE_OBJECT, hostsOpenSDDL)
	setDACL(dataDir, windows.SE_FILE_OBJECT, folderOpenSDDL)
	setDACL(programDir, windows.SE_FILE_OBJECT, folderOpenSDDL)
	setDACL(`MACHINE\SYSTEM\CurrentControlSet\Services\`+serviceName, windows.SE_REGISTRY_KEY, regOpenSDDL)
}
