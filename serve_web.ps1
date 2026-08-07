# 简单的 HTTP 服务器，用于托管 WebController
$port = 8080
$root = "H:\AndroidRemoteControl\WebController"

Add-Type -AssemblyName System.Web
$listener = New-Object System.Net.HttpListener
$listener.Prefixes.Add("http://localhost:$port/")
$listener.Start()
Write-Host "HTTP 服务器已启动: http://localhost:$port/"
Write-Host "按 Ctrl+C 停止"
Write-Host ""

while ($listener.IsListening) {
    $context = $listener.GetContext()
    $request = $context.Request
    $response = $context.Response
    
    $path = $request.Url.AbsolutePath
    if ($path -eq "/" -or $path -eq "") { $path = "/index.html" }
    
    $filePath = Join-Path $root ($path.TrimStart("/"))
    
    if (Test-Path $filePath -PathType Leaf) {
        $ext = [System.IO.Path]::GetExtension($filePath).ToLower()
        $contentType = switch ($ext) {
            ".html" { "text/html; charset=utf-8" }
            ".js" { "application/javascript; charset=utf-8" }
            ".css" { "text/css; charset=utf-8" }
            ".json" { "application/json; charset=utf-8" }
            ".png" { "image/png" }
            ".jpg" { "image/jpeg" }
            ".svg" { "image/svg+xml" }
            default { "application/octet-stream" }
        }
        
        $content = [System.IO.File]::ReadAllBytes($filePath)
        $response.ContentType = $contentType
        $response.ContentLength64 = $content.Length
        $response.StatusCode = 200
        $response.OutputStream.Write($content, 0, $content.Length)
        Write-Host "[200] $path -> $contentType ($($content.Length) bytes)"
    } else {
        $response.StatusCode = 404
        $msg = [System.Text.Encoding]::UTF8.GetBytes("404 Not Found: $path")
        $response.OutputStream.Write($msg, 0, $msg.Length)
        Write-Host "[404] $path"
    }
    
    # 添加 CORS 头，方便测试
    $response.Headers.Add("Access-Control-Allow-Origin", "*")
    $response.Close()
}
