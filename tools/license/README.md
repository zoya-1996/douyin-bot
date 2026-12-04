# 授权密钥工具

给「直播互动助手」签发进入密钥。App 里只内置**公钥**，密钥用**私钥**在你自己电脑上签发，离线验证。

## 文件

- `License.java` —— 生成钥匙对、签发密钥的小工具（单文件，JDK 17 直接运行）。
- `license-private.key` —— **私钥，机密**。已被 `.gitignore` 排除，不会进仓库，也绝不要放进 App 或发给别人。**务必备份**：丢了就没法再签新密钥（已发出去的仍然可用）。
- `license-public.key` —— 公钥（已内置进 `app/.../core/LicenseKey.kt` 的 `PUBLIC_KEY`）。

## 用法

在本目录下（`cd tools/license`），用项目里的 JDK 17：

```bash
JDK=~/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home

# 第一次：生成钥匙对（已存在时不会覆盖）
"$JDK/bin/java" License.java genkeys

# 签发一个绑定设备的密钥：<编号> 自己记的流水号，<设备号> 是用户在解锁页看到的「本机设备号」
"$JDK/bin/java" License.java issue 11 A1B2-C3D4            # 永久，只在这台手机能用
"$JDK/bin/java" License.java issue 12 A1B2-C3D4 2027-12-31 # 到这天结束失效
"$JDK/bin/java" License.java issue 13 A1B2-C3D4 +30        # 30 天后失效

# 不绑定设备的通用密钥（任意手机可用，给自己或测试用）
"$JDK/bin/java" License.java issue 14 any
"$JDK/bin/java" License.java batch 14 20                   # 编号 14~33，通用
```

## 发密钥流程（一机一码）

1. 用户装好 App，解锁页会显示「本机设备号」（如 `A1B2-C3D4`），让他复制发给你。
2. 你跑 `issue <编号> <他的设备号>`，把签出来的那串字符发回给他。
3. 他粘贴进解锁页，**只有这台手机能用**；同一个密钥给别人、在别的手机上设备号对不上，用不了。

编号只是方便你记录「哪个密钥、哪台设备给了谁」。换手机或恢复出厂设置后设备号会变，需要重新签一个；重装 App、升级版本设备号不变，老密钥照用。

## 换公钥（一般用不到）

只有在私钥泄露、想作废**所有**旧密钥时才需要：删掉两个 `.key` 文件，重新 `genkeys`，把新公钥填进 `LicenseKey.PUBLIC_KEY`，**重新打包并让所有人升级**，再重新签发密钥。日常加新密钥不需要这么做。
