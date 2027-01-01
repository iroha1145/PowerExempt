package local.powerexempt.data

/** 标签的语义：强豁免、一般豁免、只说明能力、受限。 */
enum class TagLevel(private val zh: String, private val en: String) {
    Strong("强豁免", "Strong exemption"), Partial("一般豁免", "Partial exemption"), Ability("能力", "Capability"), Restricted("受限", "Restricted");

    val label get() = tr(zh, en)
}

enum class TagGroup(private val zh: String, private val en: String) {
    Doze("Doze 白名单", "Doze allowlist"),
    PowerSave("省电模式", "Battery Saver"),
    Bucket("待机分组（App Standby）", "App Standby buckets"),
    AutoStart("自启动（HyperOS）", "Autostart (HyperOS)"),
    Background("后台运行限制", "Background restriction"),
    Data("后台移动数据", "Background mobile data"),
    Sleep("SmartPower 休眠（HyperOS）", "SmartPower sleep (HyperOS)"),
    Freeze("Greeze 场景冻结（HyperOS）", "Greeze scene freezing (HyperOS)"),
    MiPush("小米推送", "Mi Push"),
    Location("定位开关", "Location toggle"),
    ;

    val title get() = tr(zh, en)
}

/** [status] 是应用在 [mechanism] 这个机制下的状态，两者合起来就是标签全名。每段文字都是中文在前、英文在后。 */
enum class Tag(
    private val zhTitle: String, private val enTitle: String, val group: TagGroup, val level: TagLevel,
    private val zhAbout: String, private val enAbout: String, private val zhSource: String, private val enSource: String,
) {
    DozeSystem(
        "Doze·系统豁免", "Doze · System exempt", TagGroup.Doze, TagLevel.Strong,
        "系统内置白名单。熄屏休眠（Doze）期间仍可联网、持锁和运行定时任务，也不受待机分组与省电模式限制。",
        "On the system's built-in allowlist. During Doze it can still use the network, hold wakelocks and run scheduled jobs, and it isn't limited by App Standby buckets or Battery Saver.",
        "来源：sysconfig allow-in-power-save 或系统自动加入（设置界面不可改）。\n查看：dumpsys deviceidle whitelist（system 行）\n移除：dumpsys deviceidle sys-whitelist -包名（写入 /data/system/deviceidle.xml；sys-whitelist reset 恢复）",
        "Source: sysconfig allow-in-power-save, or added automatically by the system (can't be changed in Settings).\nView: dumpsys deviceidle whitelist (system lines)\nRemove: dumpsys deviceidle sys-whitelist -PACKAGE (written to /data/system/deviceidle.xml; sys-whitelist reset restores it)",
    ),
    PowerSaveExempt(
        "省电模式·豁免", "Battery Saver · Exempt", TagGroup.PowerSave, TagLevel.Strong,
        "开启省电模式时仍可后台联网和运行任务；进入 Doze 后按常规规则休眠。",
        "Can still use the network and run jobs in the background while Battery Saver is on. Once the phone enters Doze, the usual rules apply.",
        "来源：sysconfig allow-in-power-save-except-idle（Doze 白名单已自动包含此项）。\n查看：dumpsys deviceidle whitelist（system-excidle 行）",
        "Source: sysconfig allow-in-power-save-except-idle (apps on the Doze allowlist get this automatically).\nView: dumpsys deviceidle whitelist (system-excidle lines)",
    ),
    DozeUser(
        "Doze·用户豁免", "Doze · User exempt", TagGroup.Doze, TagLevel.Strong,
        "对应系统设置“电池优化 → 不优化 / 无限制”。熄屏休眠期间仍可联网和运行后台任务。",
        "Matches Settings > Battery optimization > Not optimized / Unrestricted. Can still use the network and run background jobs during Doze.",
        "来源：用户手动设置或允许应用申请（REQUEST_IGNORE_BATTERY_OPTIMIZATIONS）。\n查看：dumpsys deviceidle whitelist（user 行）\n移除：系统设置改回“优化”，或 dumpsys deviceidle whitelist -包名",
        "Source: set by the user, or granted when the app asked (REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).\nView: dumpsys deviceidle whitelist (user lines)\nRemove: switch back to “Optimized” in Settings, or dumpsys deviceidle whitelist -PACKAGE",
    ),
    DozeRemoved(
        "Doze·豁免已移除", "Doze · Exemption removed", TagGroup.Doze, TagLevel.Restricted,
        "原本在系统内置白名单中，已被手动移出，现在按普通应用接受 Doze 休眠限制。",
        "Was on the system's built-in allowlist but has been removed by hand. Doze now restricts it like any other app.",
        "查看：dumpsys deviceidle（Removed from whitelist system apps 段）\n恢复：dumpsys deviceidle sys-whitelist +包名",
        "View: dumpsys deviceidle (the “Removed from whitelist system apps” section)\nRestore: dumpsys deviceidle sys-whitelist +PACKAGE",
    ),
    BucketExempt(
        "待机分组·豁免", "Standby bucket · Exempt", TagGroup.Bucket, TagLevel.Strong,
        "处在最高优先级的 EXEMPTED(5) 分组，后台任务、闹钟与联网不受次数限制。",
        "In the top-priority EXEMPTED (5) bucket: no quota on background jobs, alarms or network access.",
        "分组共 7 档：豁免(5)、活跃(10)、工作集(20)、常用(30)、极少(40)、受限(45)、从不(50)。系统应用与 Doze 白名单通常归入 5。\n查看：am get-standby-bucket",
        "There are 7 buckets: Exempt (5), Active (10), Working set (20), Frequent (30), Rare (40), Restricted (45) and Never (50). System apps and apps on the Doze allowlist usually land in 5.\nView: am get-standby-bucket",
    ),
    BucketRestricted(
        "待机分组·受限", "Standby bucket · Restricted", TagGroup.Bucket, TagLevel.Restricted,
        "处在最严格的 RESTRICTED(45) 分组，后台任务与闹钟大约每天只放行一次。",
        "In the strictest bucket, RESTRICTED (45): background jobs and alarms run only about once a day.",
        "来源：长期未打开或后台耗电异常被降级；主动打开应用后会恢复。\n查看：am get-standby-bucket\n放宽：am set-standby-bucket 包名 active\n收紧：am set-standby-bucket 包名 restricted",
        "Source: demoted after long disuse or abnormal background drain; opening the app lifts it.\nView: am get-standby-bucket\nLoosen: am set-standby-bucket PACKAGE active\nTighten: am set-standby-bucket PACKAGE restricted",
    ),
    AutoStart(
        "自启动·允许", "Autostart · Allowed", TagGroup.AutoStart, TagLevel.Partial,
        "未打开时，允许随开机、系统广播或被其他应用拉起。",
        "When it isn't open, it may be started at boot, by system broadcasts or by other apps.",
        "来源：应用设置 → 自启动。\n查看：cmd appops query-op 10008 allow\n禁止：cmd appops set 包名 10008 ignore\n允许：cmd appops set 包名 10008 allow",
        "Source: App settings > Autostart.\nView: cmd appops query-op 10008 allow\nBlock: cmd appops set PACKAGE 10008 ignore\nAllow: cmd appops set PACKAGE 10008 allow",
    ),
    BackgroundRestricted(
        "后台运行·受限", "Background activity · Restricted", TagGroup.Background, TagLevel.Restricted,
        "已开启“后台限制”：后台任务与闹钟不运行，前台服务也会被撤掉前台状态。",
        "Background restriction is on: background jobs and alarms don't run, and foreground services lose their foreground status.",
        "查看：cmd appops query-op RUN_ANY_IN_BACKGROUND ignore\n解除：cmd appops set 包名 RUN_ANY_IN_BACKGROUND allow\n限制：cmd appops set 包名 RUN_ANY_IN_BACKGROUND ignore",
        "View: cmd appops query-op RUN_ANY_IN_BACKGROUND ignore\nLift: cmd appops set PACKAGE RUN_ANY_IN_BACKGROUND allow\nRestrict: cmd appops set PACKAGE RUN_ANY_IN_BACKGROUND ignore",
    ),
    DataExempt(
        "后台数据·豁免", "Background data · Exempt", TagGroup.Data, TagLevel.Partial,
        "开启“省流量模式”时，仍可在后台使用移动数据。",
        "Can still use mobile data in the background while Data Saver is on.",
        "按 UID 生效；设为“按流量计费”的 Wi-Fi 也算。\n查看：cmd netpolicy list restrict-background-whitelist\n加入：cmd netpolicy add restrict-background-whitelist UID\n移除：cmd netpolicy remove restrict-background-whitelist UID",
        "Applies per UID, and also covers Wi-Fi networks marked as metered.\nView: cmd netpolicy list restrict-background-whitelist\nAdd: cmd netpolicy add restrict-background-whitelist UID\nRemove: cmd netpolicy remove restrict-background-whitelist UID",
    ),
    DataRestricted(
        "后台数据·受限", "Background data · Restricted", TagGroup.Data, TagLevel.Restricted,
        "禁止在后台使用移动数据，普通 Wi-Fi 不受限。",
        "Can't use mobile data in the background. Ordinary Wi-Fi isn't affected.",
        "按 UID 生效；设为“按流量计费”的 Wi-Fi 也算。\n查看：cmd netpolicy list restrict-background-blacklist\n解除：cmd netpolicy remove restrict-background-blacklist UID",
        "Applies per UID, and also covers Wi-Fi networks marked as metered.\nView: cmd netpolicy list restrict-background-blacklist\nLift: cmd netpolicy remove restrict-background-blacklist UID",
    ),
    SleepExempt(
        "休眠·豁免", "Sleep · Exempt", TagGroup.Sleep, TagLevel.Strong,
        "整包不进入 SmartPower 后台休眠，进程保持活跃。",
        "The whole package is kept out of SmartPower background sleep, so its processes stay active.",
        "类别：hibernation（default 为系统内置，cloud control 同步至 power_pkg_white_list；查看 dumpsys smartpower policy）。",
        "Category: hibernation (“default” entries are built in; “cloud control” entries sync to power_pkg_white_list; see dumpsys smartpower policy).",
    ),
    SleepScreenOn(
        "休眠·亮屏时豁免", "Sleep · Exempt while screen on", TagGroup.Sleep, TagLevel.Partial,
        "亮屏期间不转入后台休眠，熄屏后正常休眠。",
        "Isn't put to sleep in the background while the screen is on. Sleeps normally once the screen is off.",
        "类别：screenon（云控同步至 power_screenon_white_list）。",
        "Category: screenon (synced from the cloud to power_screenon_white_list).",
    ),
    SleepProcess(
        "休眠·进程豁免", "Sleep · Process exempt", TagGroup.Sleep, TagLevel.Strong,
        "指定子进程（如 :push、:MSF）不休眠，其余进程正常受控。",
        "Named subprocesses (such as :push or :MSF) don't sleep. The rest are managed as usual.",
        "按进程名登记（云控同步至 power_proc_white_list）。",
        "Listed by process name (synced from the cloud to power_proc_white_list).",
    ),
    SleepTemporary(
        "休眠·临时豁免", "Sleep · Temporarily exempt", TagGroup.Sleep, TagLevel.Partial,
        "因播放音频、动态壁纸、VPN、进程调用等状态暂时不休眠，结束后自动恢复。",
        "Kept awake for now because of audio playback, a live wallpaper, a VPN, calls from other processes and the like. Sleep resumes once that ends.",
        "来源：dumpsys smartpower policy（UidWhiteList / PidWhiteList）。",
        "Source: dumpsys smartpower policy (UidWhiteList / PidWhiteList).",
    ),
    SleepAlarm(
        "休眠·闹钟豁免", "Sleep · Alarms exempt", TagGroup.Sleep, TagLevel.Partial,
        "后台休眠后，它的闹钟不会被休眠拦截。",
        "Its alarms still go off while it's asleep in the background.",
        "类别：alarm（云控同步至 power_alarm_white_list）。",
        "Category: alarm (synced from the cloud to power_alarm_white_list).",
    ),
    SleepService(
        "休眠·服务豁免", "Sleep · Services exempt", TagGroup.Sleep, TagLevel.Partial,
        "后台休眠后，仍允许其他应用启动或绑定它的服务。",
        "Other apps can still start or bind its services while it's asleep in the background.",
        "类别：service（云控同步至 power_service_white_list）。",
        "Category: service (synced from the cloud to power_service_white_list).",
    ),
    SleepProvider(
        "休眠·Provider 豁免", "Sleep · Providers exempt", TagGroup.Sleep, TagLevel.Partial,
        "后台休眠后，其他应用访问它的 ContentProvider 不会被休眠拦截。",
        "Other apps can still reach its content providers while it's asleep in the background.",
        "类别：provider（云控同步至 power_provider_white_list）。",
        "Category: provider (synced from the cloud to power_provider_white_list).",
    ),
    SleepBroadcast(
        "休眠·广播豁免", "Sleep · Broadcasts exempt", TagGroup.Sleep, TagLevel.Partial,
        "后台休眠后，仍向指定进程派发白名单内的广播。",
        "Allowlisted broadcasts are still delivered to the named processes while it's asleep in the background.",
        "格式为“进程名+广播 Action”拼接（云控同步至 power_broadcast_white_list）。",
        "Each entry is a process name joined to a broadcast action (synced from the cloud to power_broadcast_white_list).",
    ),
    FreezeExempt(
        "场景冻结·豁免", "Scene freeze · Exempt", TagGroup.Freeze, TagLevel.Partial,
        "启动其他应用、省电或机身发热等场景下不被冻结。",
        "Isn't frozen in scenes such as launching another app, saving power or the phone running hot.",
        "来源：settings get secure immobulus_mode_switch_restrict（allowlist 段）；冻结记录见 dumpsys greezer。",
        "Source: settings get secure immobulus_mode_switch_restrict (the allowlist part). For the freeze log, see dumpsys greezer.",
    ),
    FreezeWakeable(
        "场景冻结·可唤醒", "Scene freeze · Wakeable", TagGroup.Freeze, TagLevel.Partial,
        "冻结期间收到消息时，允许临时解冻处理。",
        "If a message arrives while it's frozen, it may be unfrozen briefly to handle it.",
        "来源：secure immobulus_mode_switch_restrict（wakeuplist 段）。",
        "Source: secure immobulus_mode_switch_restrict (the wakeuplist part).",
    ),
    MiPush(
        "小米推送·已集成", "Mi Push · Integrated", TagGroup.MiPush, TagLevel.Ability,
        "装有小米系统推送（xmsf）的组件。注册成功后，应用未运行或已冻结时，也能由系统代收通知。",
        "Includes the Xiaomi system push (xmsf) component. Once the app has registered, the system can receive notifications on its behalf even when it isn't running or is frozen.",
        "识别：pm query-receivers 含 com.xiaomi.mipush.RECEIVE_MESSAGE（只说明装了推送组件，收不收得到还看应用是否注册、通知是否打开）。\n关闭：在系统通知设置中关闭对应渠道或总开关（系统的“本地通知”开关管不到系统代发推送）。",
        "Detected by: pm query-receivers lists com.xiaomi.mipush.RECEIVE_MESSAGE (this only shows the push component is there; whether messages arrive also depends on the app registering and on notifications being on).\nTurn off: switch off the channel, or all notifications, in the system's notification settings (the system's “local notifications” switch doesn't cover pushes sent through the system).",
    ),
    LocationExempt(
        "定位开关·旧名单", "Location toggle · Legacy list", TagGroup.Location, TagLevel.Ability,
        "在旧版安卓的定位豁免名单里：关掉定位总开关后仍能获取位置。原生系统从 Android 12 起不再读取这份名单，现在多半不起作用，也与省电无关。",
        "On old Android's location bypass list, which let an app get the location even with the main Location switch off. Stock Android has ignored this list since Android 12, so it most likely does nothing now, and it has nothing to do with saving power.",
        "设置项：global location_ignore_settings_package_whitelist。",
        "Setting: global location_ignore_settings_package_whitelist.",
    ),
    ;

    val title get() = tr(zhTitle, enTitle)
    val about get() = tr(zhAbout, enAbout)
    val source get() = tr(zhSource, enSource)
    val mechanism get() = title.substringBefore('·').trim()
    val status get() = title.substringAfter('·').trim()
}

/** 某个包命中了 [tag]，[entry] 是名单里的原始条目。 */
class TagHit(val tag: Tag, val pkg: String, val entry: String)
