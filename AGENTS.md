必须按任务强度安排指定模型的子代理和思考强度(可用6.2 sol)
所有 UI 修改遵循 KernelSU 风格，包括图标。
在开始任务前，阅读相关历史记录了解相关信息；历史记录可能有些久远，请认真查找
在必要时commit
在改动所有面向普通用户的文档时，使用语言简介明了，必须让读者可以在远程仓库直接阅读（github对较大的.md文件不会显示markdown预览）
在没有要求时；全程不编译release或者对任何apk签名；
产生的临时文件均存放在external_resources文件夹中，该目录下文件不要求在任务完成后删除，如果认为可能对未来的任务有帮助可以不用删除产生的临时文件；确保该文件夹被加入至.gitignore中；
完成任务后编译debug版本apk；
在任何时候都不要对debug版本apk签名

在改动UI时，任何地方都不允许使用以下展现信息的方式：
信息1·信息2
信息1 / 信息2

如果要发布一个新版本，请使用浏览器功能，并按序号执行：
1.更改版本号；
2.修改readme.md和其他必要说明文件，不要在任何说明文件中提到测试情况（例如某个功能是否在真机测试等）；
3.编译签名apk文件；不要进行签名检查，太浪费时间；
4.commit&push
5.确保external_resources这个文件夹以及文件夹中的文件没有被提交到远程仓库；确保远程仓库中没有过时的文件，面向普通用户的文档需要在readme中说明，不再设置其他入口；
6.使用浏览器在两个仓库发布Release；

仓库地址：https://github.com/Jerrey-liang/MonoIcon
Lsposed模块发布仓库：https://github.com/Xposed-Modules-Repo/com.jerrey.monoicon；该仓库只需要修改readme.md；