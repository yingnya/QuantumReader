# Android 0.4.9 Beta

com.quantstrato.linkdirect，版本码 18（0.4.9-reader-beta）。配套 Watch 1.0.46 Beta（基于 1.0.44 源码）。

- 首次打开自动展示使用必读，常驻入口为「同步 → 使用必读与教程」。配置 ID 直达华为个人信息页 https://developer.huawei.com/consumer/cn/personalcenter/myInfo/personalInfo ，支持手动输入。
- 分片预处理和首批传输共用持续旋转的等待页，显示已用时间、当前步骤和真实分片进度。收到手表确认的正文字节达到本批 5% 后返回常规进度，失败、取消、断开及无正文任务会退出等待页。
- 主机通过 Android Java 静态编译、提交超时、分片及双端联调测试。登录重定向、动画和实际速度需在手机与手表配对后验收。
