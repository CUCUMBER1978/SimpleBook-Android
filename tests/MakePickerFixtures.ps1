# 为 Android 系统选图与重复导入测试生成四张有测试标记的图片。不连接设备，不读取账本。
# 在安装了微软雅黑的 Windows 上运行。默认写到项目自己的 build/audit/picker。
param([string]$OutputFolder = (Join-Path $PSScriptRoot '../build/audit/picker'))
$ErrorActionPreference = 'Stop'
New-Item -ItemType Directory -Path $OutputFolder -Force | Out-Null
$OutputFolder = (Resolve-Path -LiteralPath $OutputFolder).Path
Add-Type -AssemblyName System.Drawing
function New-SyntheticReceipt([string]$name,[string]$status,[string]$amount,[string]$label,[string]$detail,[string]$label2,[string]$detail2,[string]$bar,[string]$original = '',[string]$discount = ''){
  $img=[Drawing.Bitmap]::new(960,1600)
  $canvas=[Drawing.Graphics]::FromImage($img)
  $canvas.Clear([Drawing.Color]::White)
  $canvas.TextRenderingHint=[Drawing.Text.TextRenderingHint]::AntiAliasGridFit
  function Write-SampleField([string]$s,[int]$y,[int]$size,[int]$x,[string]$color){
    $pen=[Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml($color))
    $font=[Drawing.Font]::new('Microsoft YaHei',$size,[Drawing.FontStyle]::Regular,[Drawing.GraphicsUnit]::Pixel)
    if($x -lt 0){$x=[int]((960-$canvas.MeasureString($s,$font).Width)/2)}
    $canvas.DrawString($s,$font,$pen,$x,$y)
    $pen.Dispose()
    $font.Dispose()
  }
  $top=[Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml($bar))
  $canvas.FillRectangle($top,0,0,960,133)
  Write-SampleField '简记账  ·  本地识别测试' 32 46 -1 '#FFFFFF'
  Write-SampleField $status 290 62 -1 '#202427'
  Write-SampleField ('¥'+$amount) 428 111 -1 '#17181C'
  Write-SampleField $label 763 48 75 '#60656C'
  Write-SampleField $detail 763 48 532 '#202428'
  Write-SampleField $label2 916 48 75 '#60656C'
  Write-SampleField $detail2 916 48 532 '#202428'
  if ($original -and $discount) {
    Write-SampleField '订单金额' 1072 48 75 '#60656C'
    Write-SampleField $original 1072 48 532 '#202428'
    Write-SampleField '已优惠' 1228 48 75 '#60656C'
    Write-SampleField $discount 1228 48 532 '#202428'
  } else {
    Write-SampleField '支付方式' 1072 48 75 '#60656C'
    Write-SampleField '储蓄卡' 1072 48 532 '#202428'
  }
  Write-SampleField '仅测试用  ·  无真实资金交易' 1440 40 -1 '#727880'
  $img.Save((Join-Path $OutputFolder "$name.png"),[Drawing.Imaging.ImageFormat]::Png)
  $top.Dispose()
  $canvas.Dispose()
  $img.Dispose()
}
New-SyntheticReceipt 'BookAudit-Coffee' '支付成功' '26.38' '商户名称' '瑞幸咖啡' '实付金额' '26.38元' '#186450'
New-SyntheticReceipt 'BookAudit-Metro' '扣款成功' '3.25' '商品说明' '地铁乘车码' '扣款金额' '3.25元' '#1D539B'
New-SyntheticReceipt 'BookAudit-Wait' '交易成功' '86.12' '付款状态' '处理中' '商户名称' '同仁堂药店' '#9B5829'
New-SyntheticReceipt 'BookAudit-Discount' '支付成功' '39.28' '商户名称' '星巴克' '实付金额' '39.28元' '#196354' '52.06元' '12.78元'
Get-ChildItem -LiteralPath $OutputFolder -Filter 'BookAudit-*.png' | Format-Table Name,Length
