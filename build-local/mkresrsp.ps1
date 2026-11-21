$build = 'D:\githubrepos\powertoys\dist\build'
$lines = @()
Get-ChildItem "$build\*.resources" | ForEach-Object {
  $stem = $_.Name.Substring(0, $_.Name.Length - '.resources'.Length)
  if ($stem -eq 'Images') { $stem = 'MouseWithoutBorders.Properties.Images' }
  $lines += '-res:"' + $_.FullName + '","' + $stem + '.resources"'
}
$base = Get-Content "$build\compile.rsp"
Set-Content -Path "$build\compile2.rsp" -Value ($base + $lines) -Encoding Ascii
"res lines: $($lines.Count)"
