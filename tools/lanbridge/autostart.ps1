# 中转站电脑端：计划任务开机自启的安装 / 卸载 / 查看
# 用法：
#   powershell -ExecutionPolicy Bypass -File tools\lanbridge\autostart.ps1 -Action install
#   ... -Action remove | -Action status
param(
    [ValidateSet("install", "remove", "status")]
    [string]$Action = "status",
    [string]$TaskName = "LanBridgePeer"
)

$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$launcher = Join-Path $scriptDir "start-peer.cmd"

function Show-Status {
    $task = Get-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue
    if ($null -eq $task) {
        Write-Host "未安装计划任务 $TaskName"
        return
    }
    $info = Get-ScheduledTaskInfo -TaskName $TaskName
    Write-Host "任务=$TaskName 状态=$($task.State) 上次运行=$($info.LastRunTime) 结果=$($info.LastTaskResult)"
}

if ($Action -eq "remove") {
    Unregister-ScheduledTask -TaskName $TaskName -Confirm:$false -ErrorAction SilentlyContinue
    Write-Host "已移除计划任务 $TaskName"
    return
}

if ($Action -eq "status") {
    Show-Status
    return
}

# ---- install
if (-not (Test-Path $launcher)) { throw "找不到启动脚本：$launcher" }

$quote = [char]34
$quotedLauncher = $quote + $launcher + $quote
$arguments = "/c " + $quotedLauncher

# 登录时启动（不是开机时）：toast 与托盘都要用户会话
$taskAction = New-ScheduledTaskAction -Execute "cmd.exe" -Argument $arguments -WorkingDirectory $scriptDir
$trigger = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME
$settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable -ExecutionTimeLimit ([TimeSpan]::Zero) -MultipleInstances IgnoreNew
$userId = $env:USERDOMAIN + [char]92 + $env:USERNAME
$principal = New-ScheduledTaskPrincipal -UserId $userId -LogonType Interactive -RunLevel Limited

Register-ScheduledTask -TaskName $TaskName -Action $taskAction -Trigger $trigger -Settings $settings -Principal $principal -Description "LanBridge peer (RKH transfer)" -Force | Out-Null
Write-Host "已安装：登录后自动运行 $launcher"
Show-Status
