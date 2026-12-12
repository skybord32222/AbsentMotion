$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$root = (Resolve-Path "$PSScriptRoot/..").Path
Set-Location $root
$preflight = $env:GITHUB_EVENT_NAME -eq 'workflow_dispatch' -and $env:GITHUB_REF -eq 'refs/heads/main'
if (!$preflight -and $env:GITHUB_REF -notlike 'refs/tags/physics-candidate-*') { throw 'Candidate tag required' }
if ((git rev-parse HEAD) -ne $env:GITHUB_SHA) { throw 'Checkout does not match tag' }
$env:JAVA_HOME = $env:JAVA_HOME_21_X64
if (!(Test-Path "$env:JAVA_HOME/bin/jpackage.exe")) {throw 'JDK 21 with jpackage required'}
$env:PATH = "$env:JAVA_HOME/bin;$env:ProgramFiles/LLVM/bin;$env:PATH"
$vs = & "${env:ProgramFiles(x86)}/Microsoft Visual Studio/Installer/vswhere.exe" -latest -products '*' -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
if (!$vs) { throw 'MSVC x64 tools required' }
cmd /c "`"$vs/VC/Auxiliary/Build/vcvars64.bat`" >nul && set" | ForEach-Object {
    if ($_ -match '^([^=]+)=(.*)$') { [Environment]::SetEnvironmentVariable($matches[1], $matches[2], 'Process') }
}
if (!(Get-Command nasm -ErrorAction Ignore)) {
    choco install nasm --version=2.16.03 -y --no-progress
    $env:PATH += ";$env:ProgramFiles/NASM;${env:ProgramFiles(x86)}/NASM"
}
foreach ($tool in 'clang-cl','clang','llvm-ar','nasm','cmake','ninja','cl','python') { Get-Command $tool | Out-Null }
function CheckoutPin($dir,$url,$sha) {
    git init -q $dir
    git -C $dir config --local core.autocrlf false
    git -C $dir config --local core.eol lf
    git -C $dir fetch -q --depth=1 $url $sha
    git -C $dir checkout -q --detach FETCH_HEAD
    if ((git -C $dir rev-parse HEAD) -ne $sha) { throw "Wrong pin: $dir" }
}
$env:SKIA_DIR = "$root/third_party/skia"
CheckoutPin $env:SKIA_DIR https://skia.googlesource.com/skia 95ee33d7ec7791ab9c071675710a14fe6408ae4f
$gn = "$env:RUNNER_TEMP/gn"
CheckoutPin $gn https://gn.googlesource.com/gn b2afae122eeb6ce09c52d63f67dc53fc517dbdc8
Push-Location $gn
python "$root/windows/apply-physics-patch.py" "$root/windows/gn-msvc-string.patch"
python build/gen.py --no-last-commit-position
@('#ifndef OUT_LAST_COMMIT_POSITION_H_', '#define OUT_LAST_COMMIT_POSITION_H_', '#define LAST_COMMIT_POSITION_NUM 0', '#define LAST_COMMIT_POSITION "0 (b2afae122eeb)"', '#endif') | Set-Content out/last_commit_position.h -Encoding ascii
ninja -C out gn.exe
$gnExe = (Resolve-Path -LiteralPath "out/gn.exe").Path
& $gnExe --version
Pop-Location
python tools/skia_sync.py $env:SKIA_DIR
Push-Location $env:SKIA_DIR
foreach ($patch in (Get-ChildItem "$root/tools/skia-patches/*.patch" | Sort-Object Name)) { python "$root/windows/apply-physics-patch.py" $patch.FullName }
$out = 'out/win-ft-x64'
New-Item -ItemType Directory -Force $out | Out-Null
$vc = $vs.Replace([char]92,[char]47)+'/VC'
@('target_cpu = "x64"',('clang_win = "'+$env:ProgramFiles.Replace([char]92,[char]47)+'/LLVM"'),('win_vc = "'+$vc+'"')) + (Get-Content "$root/windows/skia-args.gn") | Set-Content "$out/args.gn" -Encoding ascii
& $gnExe gen $out
ninja -C $out skia skparagraph skshaper skunicode_core skunicode_icu
$icu = Get-ChildItem $out -Recurse -Filter icudtl.dat | Select-Object -First 1
if (!$icu) {throw 'Pinned Skia build did not generate ICU data'}
New-Item -ItemType Directory -Force out/win-x64 | Out-Null
Copy-Item $icu.FullName out/win-x64/icudtl.dat
Pop-Location
if ((git -C third_party/FFamp rev-parse HEAD) -ne 'f243d13f3e100dee88b62ca9f99107a27719d93d') {throw 'Unexpected FFamp pin'}
$env:FFAMP_DEPS = "$env:RUNNER_TEMP/ffamp-deps"
$bash = "$env:ProgramFiles/Git/bin/bash.exe"
& $bash -c 'set -eu; for t in tar curl sed sha256sum python clang-cl clang llvm-ar cmake ninja nasm cl; do command -v "$t" >/dev/null; done; python -m pip --version'
$env:PIP_CONSTRAINT = "$env:RUNNER_TEMP/physics-pip-constraint.txt"
'meson==1.7.2' | Set-Content $env:PIP_CONSTRAINT -Encoding ascii
& $bash third_party/FFamp/third_party/build_windows.sh $env:FFAMP_DEPS.Replace([char]92,[char]47) "$($env:RUNNER_TEMP.Replace([char]92,[char]47))/ffamp-work"
./gradlew.bat -p pc createDistributable -PphysicsCandidate=true --no-daemon
$image = "$root/pc/build/compose/binaries/main/app/AbsentMotion"
if (!(Test-Path "$image/AbsentMotion.exe")) {throw 'Portable launcher missing'}
Get-ChildItem $image -Recurse -Filter AbsentMotionSetup.exe | Remove-Item
foreach ($file in 'AbsentMotion.cfg','amdesktop.dll','icudtl.dat','jli.dll','jvm.dll','modules') {
    if (!(Get-ChildItem $image -Recurse -File -Filter $file | Where-Object Length -gt 0)) {throw "Image incomplete: $file"}
}
if (!(Select-String -Quiet -Path "$image/app/AbsentMotion.cfg" -Pattern '^-?java-options=-Dam\.physicsCandidate=true$')) {throw 'Isolated candidate profile not embedded'}
$png = "$env:RUNNER_TEMP/physics-smoke.png"
$fixture = "$root/testdata/physics/drop-and-bake.xml"
$proc = Start-Process "$image/AbsentMotion.exe" -ArgumentList "--render `"$fixture`" `"$png`" 0" -PassThru
if (!$proc.WaitForExit(90000)) { $proc.Kill(); throw 'Packaged native render timed out' }
if ($proc.ExitCode -ne 0 -or !(Test-Path $png)) {throw 'Packaged native render failed'}
$bytes=[IO.File]::ReadAllBytes($png)
if ($bytes.Length -lt 100 -or [BitConverter]::ToString($bytes,0,8) -ne '89-50-4E-47-0D-0A-1A-0A') {throw 'Output is not a PNG'}
"Unsigned portable physics test build: $env:GITHUB_SHA. Extract the entire folder before launching. Your normal AbsentMotion project folder is not used." | Set-Content "$image/READ-ME.txt"
Compress-Archive -Path $image -DestinationPath "$root/physics-windows-x64.zip" -CompressionLevel Fastest
