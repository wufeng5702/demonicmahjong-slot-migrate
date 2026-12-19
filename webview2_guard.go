package main

import (
	"os"

	"github.com/wailsapp/wails/v3/pkg/application"
	"github.com/wailsapp/wails/v3/pkg/w32"
)

const webView2DownloadURL = "https://go.microsoft.com/fwlink/p/?LinkId=2124703"

// ensureWebView2 prompts the user to install the WebView2 runtime when it is
// missing. Without this the window silently fails to initialize and the
// process exits without any visible message.
func ensureWebView2(app *application.App) {
	version, _ := app.Env.Info().PlatformInfo["WebView2"].(string)
	if version != "" {
		return
	}

	const title = "缺少 WebView2 运行时"
	const message = "本程序依赖 Microsoft Edge WebView2 运行时，当前电脑未安装。\n\n是否打开下载页面？"

	if w32.MessageBox(0, message, title, w32.MB_YESNO|w32.MB_ICONWARNING) == w32.IDYES {
		err := w32.ShellExecute(0, "open", webView2DownloadURL, "", "", w32.SW_SHOWNORMAL)
		if err != nil {
			w32.MessageBox(0, "无法打开浏览器，请手动下载：\n"+webView2DownloadURL, title, w32.MB_OK|w32.MB_ICONERROR)
		}
	}
	os.Exit(1)
}
