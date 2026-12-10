' RKH PC agent launcher (no console window).
'
' Put a SHORTCUT to this file into shell:startup (Win+R -> shell:startup).
' Do not move this file away from the .bat next to it.

Option Explicit
Dim shell, fso, baseDir, batPath, logPath, exitCode

Set shell = CreateObject("WScript.Shell")
Set fso = CreateObject("Scripting.FileSystemObject")

baseDir = fso.GetParentFolderName(WScript.ScriptFullName)
batPath = baseDir & "\rkh-pc-agent-start.bat"
logPath = shell.ExpandEnvironmentStrings("%LOCALAPPDATA%") & "\rkh-pc-agent.log"

If Not fso.FileExists(batPath) Then
  MsgBox "rkh-pc-agent-start.bat not found next to this script:" & vbCrLf & batPath, 16, "RKH PC Agent"
  WScript.Quit 1
End If

' 0 = hidden window, False = do not wait for it to finish
exitCode = shell.Run("cmd /c """ & batPath & """ >> """ & logPath & """ 2>&1", 0, False)
