package local.powerexempt.data

/** 标签的语义：强豁免、一般豁免、只说明能力、受限。 */
enum class TagLevel(val label: String) { Strong("强豁免"), Partial("一般豁免"), Ability("能力"), Restricted("受限") }

enum class TagGroup(val title: String) {
    Doze("Doze 白名单"),
    PowerSave("省电模式"),
    Bucket("待机分组（App Standby）"),
    AutoStart("自启动（HyperOS）"),
    Background("后台运行限制"),
    Data("后台移动数据"),
    Sleep("SmartPower 休眠（HyperOS）"),
    Freeze("Greeze 场景冻结（HyperOS）"),
    MiPush("小米推送"),
    Location("定位开关"),
}

/** [status] 是应用在 [mechanism] 这个机制下的状态，两者合起来就是标签全名。 */
enum class Tag(val title: String, val group: TagGroup, val level: TagLevel, val about: String, val source: String) {
    DozeSystem(
        "Doze·系统豁免", TagGroup.Doze, TagLevel.Strong,
        "系统内置白名单。熄屏休眠（Doze）期间仍可联网、持锁和运行定时任务，也不受待机分组与省电模式限制。",
        "来源：sysconfig allow-in-power-save 或系统自动加入（设置界面不可改）。\n查看：dumpsys deviceidle whitelist（system 行）\n移除：dumpsys deviceidle sys-whitelist -包名（写入 /data/system/deviceidle.xml；sys-whitelist reset 恢复）",
    ),
    PowerSaveExempt(
        "省电模式·豁免", TagGroup.PowerSave, TagLevel.Strong,
        "开启省电模式时仍可后台联网和运行任务；进入 Doze 后按常规规则休眠。",
        "来源：sysconfig allow-in-power-save-except-idle（Doze 白名单已自动包含此项）。\n查看：dumpsys deviceidle whitelist（system-excidle 行）",
    ),
    DozeUser(
        "Doze·用户豁免", TagGroup.Doze, TagLevel.Strong,
        "对应系统设置“电池优化 → 不优化 / 无限制”。熄屏休眠期间仍可联网和运行后台任务。",
        "来源：用户手动设置或允许应用申请（REQUEST_IGNORE_BATTERY_OPTIMIZATIONS）。\n查看：dumpsys deviceidle whitelist（user 行）\n移除：系统设置改回“优化”，或 dumpsys deviceidle whitelist -包名",
    ),
    DozeRemoved(
        "Doze·豁免已移除", TagGroup.Doze, TagLevel.Restricted,
        "原本在系统内置白名单中，已被手动移出，现在按普通应用接受 Doze 休眠限制。",
        "查看：dumpsys deviceidle（Removed from whitelist system apps 段）\n恢复：dumpsys deviceidle sys-whitelist +包名",
    ),
    BucketExempt(
        "待机分组·豁免", TagGroup.Bucket, TagLevel.Strong,
        "处在最高优先级的 EXEMPTED(5) 分组，后台任务、闹钟与联网不受次数限制。",
        "分组共 7 档：豁免(5)、活跃(10)、工作集(20)、常用(30)、极少(40)、受限(45)、从不(50)。系统应用与 Doze 白名单通常归入 5。\n查看：am get-standby-bucket",
    ),
    BucketRestricted(
        "待机分组·受限", TagGroup.Bucket, TagLevel.Restricted,
        "处在最严格的 RESTRICTED(45) 分组，后台任务与闹钟大约每天只放行一次。",
        "来源：长期未打开或后台耗电异常被降级；主动打开应用后会恢复。\n查看：am get-standby-bucket\n放宽：am set-standby-bucket 包名 active\n收紧：am set-standby-bucket 包名 restricted",
    ),
    AutoStart(
        "自启动·允许", TagGroup.AutoStart, TagLevel.Partial,
        "未打开时，允许随开机、系统广播或被其他应用拉起。",
        "来源：应用设置 → 自启动。\n查看：cmd appops query-op 10008 allow\n禁止：cmd appops set 包名 10008 ignore\n允许：cmd appops set 包名 10008 allow",
    ),
    BackgroundRestricted(
        "后台运行·受限", TagGroup.Background, TagLevel.Restricted,
        "已开启“后台限制”：后台任务与闹钟不运行，前台服务也会被撤掉前台状态。",
        "查看：cmd appops query-op RUN_ANY_IN_BACKGROUND ignore\n解除：cmd appops set 包名 RUN_ANY_IN_BACKGROUND allow\n限制：cmd appops set 包名 RUN_ANY_IN_BACKGROUND ignore",
    ),
    DataExempt(
        "后台数据·豁免", TagGroup.Data, TagLevel.Partial,
        "开启“省流量模式”时，仍可在后台使用移动数据。",
        "按 UID 生效；设为“按流量计费”的 Wi-Fi 也算。\n查看：cmd netpolicy list restrict-background-whitelist\n加入：cmd netpolicy add restrict-background-whitelist UID\n移除：cmd netpolicy remove restrict-background-whitelist UID",
    ),
    DataRestricted(
        "后台数据·受限", TagGroup.Data, TagLevel.Restricted,
        "禁止在后台使用移动数据，普通 Wi-Fi 不受限。",
        "按 UID 生效；设为“按流量计费”的 Wi-Fi 也算。\n查看：cmd netpolicy list restrict-background-blacklist\n解除：cmd netpolicy remove restrict-background-blacklist UID",
    ),
    SleepExempt(
        "休眠·豁免", TagGroup.Sleep, TagLevel.Strong,
        "整包不进入 SmartPower 后台休眠，进程保持活跃。",
        "类别：hibernation（default 为系统内置，cloud control 同步至 power_pkg_white_list；查看 dumpsys smartpower policy）。",
    ),
    SleepScreenOn(
        "休眠·亮屏时豁免", TagGroup.Sleep, TagLevel.Partial,
        "亮屏期间不转入后台休眠，熄屏后正常休眠。",
        "类别：screenon（云控同步至 power_screenon_white_list）。",
    ),
    SleepProcess(
        "休眠·进程豁免", TagGroup.Sleep, TagLevel.Strong,
        "指定子进程（如 :push、:MSF）不休眠，其余进程正常受控。",
        "按进程名登记（云控同步至 power_proc_white_list）。",
    ),
    SleepTemporary(
        "休眠·临时豁免", TagGroup.Sleep, TagLevel.Partial,
        "因播放音频、动态壁纸、VPN、进程调用等状态暂时不休眠，结束后自动恢复。",
        "来源：dumpsys smartpower policy（UidWhiteList / PidWhiteList）。",
    ),
    SleepAlarm(
        "休眠·闹钟豁免", TagGroup.Sleep, TagLevel.Partial,
        "后台休眠后，它的闹钟不会被休眠拦截。",
        "类别：alarm（云控同步至 power_alarm_white_list）。",
    ),
    SleepService(
        "休眠·服务豁免", TagGroup.Sleep, TagLevel.Partial,
        "后台休眠后，仍允许其他应用启动或绑定它的服务。",
        "类别：service（云控同步至 power_service_white_list）。",
    ),
    SleepProvider(
        "休眠·Provider 豁免", TagGroup.Sleep, TagLevel.Partial,
        "后台休眠后，其他应用访问它的 ContentProvider 不会被休眠拦截。",
        "类别：provider（云控同步至 power_provider_white_list）。",
    ),
    SleepBroadcast(
        "休眠·广播豁免", TagGroup.Sleep, TagLevel.Partial,
        "后台休眠后，仍向指定进程派发白名单内的广播。",
        "格式为“进程名+广播 Action”拼接（云控同步至 power_broadcast_white_list）。",
    ),
    FreezeExempt(
        "场景冻结·豁免", TagGroup.Freeze, TagLevel.Partial,
        "启动其他应用、省电或机身发热等场景下不被冻结。",
        "来源：settings get secure immobulus_mode_switch_restrict（allowlist 段）；冻结记录见 dumpsys greezer。",
    ),
    FreezeWakeable(
        "场景冻结·可唤醒", TagGroup.Freeze, TagLevel.Partial,
        "冻结期间收到消息时，允许临时解冻处理。",
        "来源：secure immobulus_mode_switch_restrict（wakeuplist 段）。",
    ),
    MiPush(
        "小米推送·已集成", TagGroup.MiPush, TagLevel.Ability,
        "装有小米系统推送（xmsf）的组件。注册成功后，应用未运行或已冻结时，也能由系统代收通知。",
        "识别：pm query-receivers 含 com.xiaomi.mipush.RECEIVE_MESSAGE（只说明装了推送组件，收不收得到还看应用是否注册、通知是否打开）。\n关闭：在系统通知设置中关闭对应渠道或总开关（系统的“本地通知”开关管不到系统代发推送）。",
    ),
    LocationExempt(
        "定位开关·旧名单", TagGroup.Location, TagLevel.Ability,
        "在旧版安卓的定位豁免名单里：关掉定位总开关后仍能获取位置。原生系统从 Android 12 起不再读取这份名单，现在多半不起作用，也与省电无关。",
        "设置项：global location_ignore_settings_package_whitelist。",
    ),
    ;

    val mechanism = title.substringBefore('·')
    val status = title.substringAfter('·')
}

/** 某个包命中了 [tag]，[entry] 是名单里的原始条目。 */
class TagHit(val tag: Tag, val pkg: String, val entry: String)
