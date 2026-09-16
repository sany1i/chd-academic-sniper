# 生成桌面快捷方式与图标 (可重复运行)
#   1) 用应用主色 (#ae1c1c 红 / #f59a23 橙) 绘制「票根 + 闪电」图标, 输出多尺寸 ICO;
#   2) 在桌面创建指向「第2步_启动抢票助手.bat」的快捷方式并套用该图标。
# 用法: pwsh -File tools\make_shortcut.ps1 [-IconOnly]
param([switch]$IconOnly)   # -IconOnly: 只重绘图标, 不动桌面快捷方式

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$root    = Split-Path -Parent $PSScriptRoot          # 项目根目录
$icoPath = Join-Path $root '学术活动抢票助手.ico'
$batPath = Join-Path $root '第2步_启动抢票助手.bat'
$desktop = [Environment]::GetFolderPath('Desktop')
$lnkPath = Join-Path $desktop '学术活动抢票助手.lnk'

if (-not (Test-Path $batPath)) { throw "未找到启动脚本: $batPath" }

# ---------- 1. 绘制 1024x1024 母版, 再降采样成多尺寸 ICO ----------

function New-RoundedPath([single]$x, [single]$y, [single]$w, [single]$h, [single]$r) {
  $p = New-Object System.Drawing.Drawing2D.GraphicsPath
  $d = 2 * $r
  $p.AddArc($x, $y, $d, $d, 180, 90)
  $p.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
  $p.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
  $p.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
  $p.CloseFigure()
  return $p
}

$canvas = New-Object System.Drawing.Bitmap 1024, 1024
$g = [System.Drawing.Graphics]::FromImage($canvas)
$g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality

# 1.1 圆角底: 主色渐变 (#c42424 -> #8a1111)
$bgPath = New-RoundedPath 20 20 984 984 200
$bgBrush = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
  (New-Object System.Drawing.Point 20, 20),
  (New-Object System.Drawing.Point 1004, 1004),
  [System.Drawing.ColorTranslator]::FromHtml('#c42424'),
  [System.Drawing.ColorTranslator]::FromHtml('#8a1111'))
$g.FillPath($bgBrush, $bgPath)

# 1.2 白色票根 (左右边缘各内凹一个半圆撕票口 —— 缺口必须做进轮廓, 否则会变成向外凸的白块)
$r = 48; $nr = 52
$x0 = 170; $y0 = 300; $w = 684; $h = 424
$cy = $y0 + $h / 2
$ticket = New-Object System.Drawing.Drawing2D.GraphicsPath
$ticket.AddArc($x0, $y0, 2 * $r, 2 * $r, 180, 90)                              # 左上圆角
$ticket.AddArc($x0 + $w - 2 * $r, $y0, 2 * $r, 2 * $r, 270, 90)                 # 右上圆角
$ticket.AddArc($x0 + $w - $nr, $cy - $nr, 2 * $nr, 2 * $nr, 270, -180)          # 右撕票口(向内凹)
$ticket.AddArc($x0 + $w - 2 * $r, $y0 + $h - 2 * $r, 2 * $r, 2 * $r, 0, 90)     # 右下圆角
$ticket.AddArc($x0, $y0 + $h - 2 * $r, 2 * $r, 2 * $r, 90, 90)                  # 左下圆角
$ticket.AddArc($x0 - $nr, $cy - $nr, 2 * $nr, 2 * $nr, 90, -180)                # 左撕票口(向内凹)
$ticket.CloseFigure()
$g.FillPath([System.Drawing.Brushes]::White, $ticket)

# 1.3 票根虚线 (撕票线)
$dashPen = New-Object System.Drawing.Pen ([System.Drawing.Color]::FromArgb(150, 174, 28, 28)), 13
$dashPen.DashPattern = [single[]]@(2.0, 1.5)
$g.DrawLine($dashPen, 742, 338, 742, 686)

# 1.4 橙色闪电 (抢占速度)
$bolt = [System.Drawing.PointF[]]@(
  (New-Object System.Drawing.PointF 565, 332),
  (New-Object System.Drawing.PointF 316, 588),
  (New-Object System.Drawing.PointF 466, 588),
  (New-Object System.Drawing.PointF 420, 700),
  (New-Object System.Drawing.PointF 668, 436),
  (New-Object System.Drawing.PointF 516, 436)
)
$boltBrush = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#f59a23'))
$g.FillPolygon($boltBrush, $bolt)
$g.Dispose()

# 1.5 降采样 + 打包 ICO (PNG 压缩条目, Vista 以上原生支持)
$sizes = 16, 20, 24, 32, 48, 64, 128, 256
$frames = @()
foreach ($s in $sizes) {
  $small = New-Object System.Drawing.Bitmap $s, $s
  $sg = [System.Drawing.Graphics]::FromImage($small)
  $sg.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
  $sg.CompositingQuality = [System.Drawing.Drawing2D.CompositingQuality]::HighQuality
  $sg.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
  $sg.DrawImage($canvas, 0, 0, $s, $s)
  $sg.Dispose()
  $ms = New-Object System.IO.MemoryStream
  $small.Save($ms, [System.Drawing.Imaging.ImageFormat]::Png)
  $frames += [pscustomobject]@{ Size = $s; Bytes = $ms.ToArray() }
  $ms.Dispose(); $small.Dispose()
}
$canvas.Dispose()

$fs = [System.IO.File]::Create($icoPath)
$bw = New-Object System.IO.BinaryWriter($fs)
$bw.Write([uint16]0); $bw.Write([uint16]1); $bw.Write([uint16]$frames.Count)
$offset = 6 + 16 * $frames.Count
foreach ($f in $frames) {
  $dim = if ($f.Size -ge 256) { 0 } else { $f.Size }
  $bw.Write([byte]$dim); $bw.Write([byte]$dim)
  $bw.Write([byte]0); $bw.Write([byte]0)
  $bw.Write([uint16]1); $bw.Write([uint16]32)
  $bw.Write([uint32]$f.Bytes.Length); $bw.Write([uint32]$offset)
  $offset += $f.Bytes.Length
}
foreach ($f in $frames) { $bw.Write($f.Bytes) }
$bw.Flush(); $bw.Close(); $fs.Close()
Write-Host ("图标已生成: {0} ({1} 字节, 含 {2} 个尺寸)" -f $icoPath, (Get-Item $icoPath).Length, $frames.Count)

# ---------- 2. 创建桌面快捷方式 ----------
if ($IconOnly) {
  Write-Host '已跳过桌面快捷方式 (--IconOnly)。'
  return
}

$shell = New-Object -ComObject WScript.Shell
$lnk = $shell.CreateShortcut($lnkPath)
$lnk.TargetPath       = $batPath
$lnk.WorkingDirectory = $root
$lnk.IconLocation     = "$icoPath,0"
$lnk.Description      = '长安大学学术活动抢票助手 - 双击启动抢票大屏 (http://localhost:3000)'
$lnk.WindowStyle      = 1      # 常规窗口: 异常退出时的 pause 提示可见
$lnk.Save()
Write-Host ("快捷方式已创建: {0}" -f $lnkPath)
