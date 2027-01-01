package local.powerexempt.data

/**
 * 服务能执行的全部命令。都是只读查询。执行命令的进程按名字取用，界面进程不能传入任何命令文本，走 Shizuku 和走 root 都一样。
 * dumpsys 默认只等 10 秒，超时了也不报错，所以都放宽到 30 秒。[onDemand] 的几条较慢，打开对应页面时才跑。
 */
enum class Query(val command: String, val onDemand: Boolean = false) {
    Packages("pm list packages -U"),
    AllPackages("pm list packages -U -u"),
    ThirdParty("pm list packages -3"),
    Buckets("am get-standby-bucket"),

    /** 有的系统不认 --usage（安卓 13 初版就没有），开头不对时改从完整输出里取同一段。原话留在第一行，两边都没有时能看到系统说了什么。 */
    Usage(
        "dumpsys -t 30 batterystats --usage | { IFS= read -r first; echo \"\$first\"; case \"\$first\" in *'Estimated power use'*) cat;; " +
            "*) dumpsys -t 30 batterystats --charged | sed -n '/Estimated power use/,/^ *\$/p';; esac; }",
    ),
    Checkin("dumpsys -t 30 batterystats -c | grep -E '^9,[0-9]+,l,(bt|pr|wua|blem|kwl|wr|dc|m|nt|awl|wl|jb|sr|wfl|cam|aud|vid|fla|gn|sgt|wsgt|br|gcf|ctf),'"),
    PowerProfile("dumpsys -t 30 batterystats --power-profile | grep -E 'cpu[.]core_(speeds|power)[.]'"),
    Reset("dumpsys -t 30 batterystats --history | grep -A1 'RESET:TIME' | tail -1"),
    Alarms(
        "dumpsys -t 30 alarm | grep -E 'nowELAPSED=|^  [A-Z0-9]|Alarm\\{|^ +(tag|type|whenElapsed)=|running, [0-9]+ wakeups:|" +
            "wakes [0-9]+ alarms, last|^ +\\*w?alarm\\*:'",
    ),
    IdleSettings("dumpsys -t 30 deviceidle | sed -n '/^  Settings:/,/^  Idling history/p'"),
    IdleWhitelist("dumpsys -t 30 deviceidle whitelist"),
    IdleRemoved("dumpsys -t 30 deviceidle | sed -n '/Removed from whitelist system apps:/,/Whitelist user apps:/p'"),
    AutoStart("cmd appops query-op 10008 allow"),
    RunAny("cmd appops query-op RUN_ANY_IN_BACKGROUND ignore"),
    DataAllowed("cmd netpolicy list restrict-background-whitelist"),
    DataDenied("cmd netpolicy list restrict-background-blacklist"),
    SmartPower("dumpsys -t 30 smartpower policy | sed -n '/^PackageWhiteList:/,/^InterceptPackageList:/p'"),
    Immobulus("settings get secure immobulus_mode_switch_restrict"),
    LocationBypass("settings get global location_ignore_settings_package_whitelist"),
    MiPush("pm query-receivers --brief -a com.xiaomi.mipush.RECEIVE_MESSAGE"),
    Lru("dumpsys -t 30 activity lru"),
    Services("dumpsys -t 30 activity services"),
    Greezer("dumpsys -t 30 greezer"),
    Notifications("""dumpsys -t 30 notification | grep -F -e mId=\'mipush\| -e 'AppSettings: '"""),
    BluetoothScan("dumpsys -t 30 bluetooth_manager | sed -n '/Controlled Background Scanner/,/^Profile:/p'"),

    History(
        "dumpsys -t 30 batterystats --history | grep -F -e 'TIME: ' -e ' START' -e 'running' -e '+screen' -e '-screen' -e 'plugged' -e ' charge=' -e ' temp=' " +
            "-e 'wake_reason=' -e 'wakeupap=' -e 'longwake=' -e 'screenwake=' | " +
            "awk '/RESET:TIME/{n=0} {a[n++]=\$0} END{for(i=0;i<n;i++) print a[i]}'",
        onDemand = true,
    ),
    ProcessLog("logcat -b events -d -v epoch | sed -n -E '2p; / (am_proc_start|am_kill|am_proc_died) *: /p'", onDemand = true),
    Memory("dumpsys -t 30 meminfo -c", onDemand = true),
}
