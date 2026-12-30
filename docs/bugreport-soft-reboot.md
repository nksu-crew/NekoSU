# [Bug] ncore soft-reboot 静默返回，init 拒绝停止 zygote_secondary

**状态**　未解决。设备上连续三次执行均未观察到软重启。当前工作区仍包含下文描述的错误处理问题。

## 环境

- Android 17（API 37），arm64，内核 5.15.197-android13-8-00017-g6a42d5ffa908-ab15936251
- SELinux Enforcing
- 在 Termux 中执行 su，UID 和 GID 均为 0，安全上下文为 `u:r:untrusted_app_27:s0:c81,c257,c512,c768`
- `/data/adb/nksu/bin/ncore` 是指向 `/data/adb/ncore` 的符号链接。已安装二进制的版本和提交号未确认。

## 复现步骤

仅在可中断的测试设备上执行。软重启成功时会中断当前会话，旧版命令失败也可能改变启动状态。

1. 在 Termux 中执行 `su`，用 `id` 确认 UID 和安全上下文。
2. 记录 `getprop sys.boot_completed` 和 `getprop init.svc.zygote_secondary` 的初值。
3. 执行一次 `ncore soft-reboot`。如果终端仍可用，立即执行 `echo $?` 记录退出码。
4. 检查服务状态和内核日志，命令见下文。

## 预期结果

系统服务停止并重新启动，启动完成后 `sys.boot_completed` 为 `1`。如果 init 拒绝停止服务，命令应报告失败并返回非零退出码，保留原有启动标志，跳过模块清理和后续启动阶段。

## 实际结果

命令无输出，立即返回提示符。原始会话未记录退出码。事后检查发现 `zygote` 和 `zygote_secondary` 均为 `running`，但 `sys.boot_completed` 为 `0`。首次执行前的属性值未记录。

内核日志中三次拒绝分别对应不同的请求进程。

```text
[  898.083513] init: Unable to set property 'ctl.stop' from uid:0 gid:0 pid:22152: Invalid permissions to perform 'stop' on 'zygote_secondary'
[  905.178016] init: Unable to set property 'ctl.stop' from uid:0 gid:0 pid:22251: Invalid permissions to perform 'stop' on 'zygote_secondary'
[  907.145798] init: Unable to set property 'ctl.stop' from uid:0 gid:0 pid:22281: Invalid permissions to perform 'stop' on 'zygote_secondary'
```

## 原因与影响

- **已确认的失败点**　init 拒绝了针对 zygote_secondary 的 ctl.stop 请求。su 会话仍处于 untrusted_app_27 域。尚未取得对应请求进程的 AVC 记录，具体 SELinux 规则及域转换情况待核实。
- **静默返回的原因**　原版 [soft_reboot.cpp](../manager/app/src/main/cpp/ncore/src/soft_reboot.cpp) 在后台进程启动后就让父进程返回，并将后台标准错误重定向至 /dev/null。调用方无法从返回结果得知服务是否已停止。
- **状态风险**　原实现在停止服务前就尝试清零启动标志。stop 返回非零或等待服务停止超时时，原实现只记录警告，可能在旧服务仍运行时执行模块清理和 post-fs-data。本次没有日志证明这些后续操作实际完成。

## 只读诊断命令

```sh
id
getenforce
getprop sys.boot_completed
getprop init.svc.zygote
getprop init.svc.zygote_secondary
dmesg | grep -E 'ctl\.stop|ctl\.start|avc:.*denied'
logcat -d -s NekoSU
```

## 修复进度与验收

建议在确认服务停止后再清零启动标志，并将停止失败反馈给调用方。设备上的权限拒绝仍待解决。

- [ ] 关联 init 日志、请求 PID 和 AVC 记录，确认请求进程的安全上下文与拒绝原因。
- [ ] 在拒绝场景验证终端显示错误、退出码非零、启动标志保持原值，且未执行模块清理。
- [ ] 在允许操作的测试环境验证服务完成重启、system_server 更换 PID、sys.boot_completed 恢复为 1。
- [ ] 单独验证管理器入口能向用户显示失败原因。本次仅复现了命令行入口。
