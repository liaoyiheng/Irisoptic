[CmdletBinding()]
param(
    [string]$CacheRoot = $(if ($env:IRIS_LIBTORRENT_DIR) { $env:IRIS_LIBTORRENT_DIR } else { 'D:\Dev\Caches\iris-native\libtorrent-2.0.11' }),
    [ValidateSet('x86_64-pc-windows-msvc', 'aarch64-linux-android', 'x86_64-linux-android')]
    [string[]]$Targets = @('x86_64-pc-windows-msvc', 'aarch64-linux-android', 'x86_64-linux-android'),
    [switch]$Force,
    [switch]$CheckOnly
)

$ErrorActionPreference = 'Stop'
$targetInfo = @{
    'x86_64-pc-windows-msvc' = @{ Libraries = @('torrent-rasterbar.lib', 'libssl.lib', 'libcrypto.lib'); Abi = $null; OpenSsl = 'VC-WIN64A' }
    'aarch64-linux-android' = @{ Libraries = @('libtorrent-rasterbar.a', 'libssl.a', 'libcrypto.a'); Abi = 'arm64-v8a'; OpenSsl = 'android-arm64' }
    'x86_64-linux-android' = @{ Libraries = @('libtorrent-rasterbar.a', 'libssl.a', 'libcrypto.a'); Abi = 'x86_64'; OpenSsl = 'android-x86_64' }
}
$Targets = @($Targets | ForEach-Object { $_.ToLowerInvariant() } | Select-Object -Unique)
if ($Targets.Count -eq 0) { throw 'At least one target is required.' }
$CacheRoot = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($CacheRoot)
$readyFile = Join-Path $CacheRoot '.ready-v2.0.11'
$buildRoot = 'D:\Dev\Caches\iris-native\_build-libtorrent-2.0.11'
$sslRoot = Join-Path $buildRoot 'openssl-install'
$downloads = 'D:\Dev\Caches\tool-downloads\libtorrent-deps'
$vcpkgDownloads = 'D:\Dev\Caches\vcpkg-downloads'
$vcpkgBinaryCache = 'D:\Dev\Caches\vcpkg-bin'
$system32 = Join-Path $env:SystemRoot 'System32'
$cmd = Join-Path $system32 'cmd.exe'
$tar = Join-Path $system32 'tar.exe'
$curl = Join-Path $system32 'curl.exe'

function Invoke-Native([string]$Program, [string[]]$Arguments) {
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Program exited with code $LASTEXITCODE." }
}

function Require-File([string]$Path) {
    if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) { throw "Missing tool or file: $Path" }
    return $Path
}

function Test-TargetCache([string]$Target) {
    $paths = @(
        'include\boost\version.hpp', 'include\boost\asio\io_service.hpp'
        'include\libtorrent\version.hpp', 'include\libtorrent\session.hpp'
        "include\$Target\openssl\configuration.h", "include\$Target\openssl\opensslv.h", "include\$Target\openssl\ssl.h"
    )
    foreach ($name in $targetInfo[$Target].Libraries) { $paths += "lib\$Target\$name" }
    foreach ($relativePath in $paths) {
        $path = Join-Path $CacheRoot $relativePath
        if (-not (Test-Path -LiteralPath $path -PathType Leaf) -or (Get-Item -LiteralPath $path).Length -eq 0) {
            return $false
        }
    }
    return $true
}

function Get-BuildTargets {
    if ($Force -or -not (Test-Path -LiteralPath $readyFile -PathType Leaf)) { return $Targets }
    $Targets | Where-Object { -not (Test-TargetCache $_) }
}

function Get-VsTools {
    $installer = Join-Path ${env:ProgramFiles(x86)} 'Microsoft Visual Studio\Installer\vswhere.exe'
    $vsRoot = Join-Path ${env:ProgramFiles(x86)} 'Microsoft Visual Studio\2022\BuildTools'
    $vsVersion = $null
    if (Test-Path -LiteralPath $installer -PathType Leaf) {
        $installations = Invoke-Native $installer @(
            '-products', 'Microsoft.VisualStudio.Product.BuildTools', '-version', '[17.0,18.0)',
            '-requires', 'Microsoft.VisualStudio.Component.VC.Tools.x86.x64', '-format', 'json'
        ) | Out-String | ConvertFrom-Json
        $selected = $installations | Where-Object installationPath -eq $vsRoot | Select-Object -First 1
        if (-not $selected) { $selected = $installations | Select-Object -First 1 }
        if ($selected) {
            $vsRoot = $selected.installationPath
            $vsVersion = $selected.catalog.productDisplayVersion
        }
    }
    $vcvars = Require-File (Join-Path $vsRoot 'VC\Auxiliary\Build\vcvars64.bat')
    $msvc = (Get-Content -LiteralPath (Join-Path $vsRoot 'VC\Auxiliary\Build\Microsoft.VCToolsVersion.default.txt') -Raw).Trim()
    $msvcBin = Join-Path $vsRoot "VC\Tools\MSVC\$msvc\bin\Hostx64\x64"
    $cmakeRoot = Join-Path $vsRoot 'Common7\IDE\CommonExtensions\Microsoft\CMake'
    $vcpkg = Join-Path $vsRoot 'VC\vcpkg'
    return @{
        Root = $vsRoot; Version = $vsVersion; Msvc = $msvc; VcVars = $vcvars
        Cl = Require-File (Join-Path $msvcBin 'cl.exe')
        NMake = Require-File (Join-Path $msvcBin 'nmake.exe')
        Dumpbin = Require-File (Join-Path $msvcBin 'dumpbin.exe')
        CMake = Require-File (Join-Path $cmakeRoot 'CMake\bin\cmake.exe')
        Ninja = Require-File (Join-Path $cmakeRoot 'Ninja\ninja.exe')
        Vcpkg = Require-File (Join-Path $vcpkg 'vcpkg.exe')
        VcpkgRoot = $vcpkg
    }
}

function Get-NdkTools {
    $ndkRoot = $null
    $candidates = @($env:ANDROID_NDK_HOME, 'D:\Dev\SDKs\Android\ndk\27.3.13750724') | Where-Object { $_ }
    foreach ($candidate in $candidates) {
        $properties = Join-Path $candidate 'source.properties'
        if (Select-String -LiteralPath $properties -Pattern '^Pkg\.Revision\s*=\s*27\.3\.13750724\s*$' -Quiet -ErrorAction SilentlyContinue) {
            $ndkRoot = (Get-Item -LiteralPath $candidate).FullName
            break
        }
    }
    if (-not $ndkRoot) { throw 'Set ANDROID_NDK_HOME to an Android NDK 27.3.13750724 installation.' }
    $bin = Join-Path $ndkRoot 'toolchains\llvm\prebuilt\windows-x86_64\bin'
    return @{
        Root = $ndkRoot; Bin = $bin
        Toolchain = Require-File (Join-Path $ndkRoot 'build\cmake\android.toolchain.cmake')
        Clang = Require-File (Join-Path $bin 'clang++.exe')
        Ar = Require-File (Join-Path $bin 'llvm-ar.exe')
        ReadElf = Require-File (Join-Path $bin 'llvm-readelf.exe')
        Make = Require-File (Join-Path $ndkRoot 'prebuilt\windows-x86_64\bin\make.exe')
    }
}

function Show-Tool([string]$Name, [string]$Path, [string]$Version) {
    Write-Host "$Name $Version : $Path"
}

function Get-Archive([string]$Url, [string]$FileName, [string]$Digest) {
    $path = Join-Path $downloads $FileName
    $algorithm = if ($Digest.Length -eq 128) { 'SHA512' } else { 'SHA256' }
    if ((Test-Path -LiteralPath $path -PathType Leaf) -and
        (-not $Digest -or (Get-FileHash -LiteralPath $path -Algorithm $algorithm).Hash -eq $Digest)) {
        return $path
    }
    $partial = "$path.partial"
    Invoke-Native $curl @('--fail', '--location', '--retry', '2', '--output', $partial, $Url)
    if ($Digest -and (Get-FileHash -LiteralPath $partial -Algorithm $algorithm).Hash -ne $Digest) { throw "Checksum mismatch: $partial" }
    Move-Item -LiteralPath $partial -Destination $path -Force
    return $path
}

function Get-Source([string]$Url, [string]$Name, [string]$Digest) {
    $destination = Join-Path $sourceRoot $Name
    if (Test-Path -LiteralPath $destination -PathType Container) { return $destination }
    $archive = Get-Archive $Url "$Name.tar.gz" $Digest
    $extract = Join-Path $runRoot "extract-$Name"
    New-Item -ItemType Directory -Path $extract | Out-Null
    Invoke-Native $tar @('-xf', $archive, '-C', $extract)
    Move-Item -LiteralPath (Join-Path $extract $Name) -Destination $destination
    return $destination
}

function Get-VsEnvironment {
    # Quoting starts after CALL to avoid cmd.exe's /s outer-quote handling.
    $lines = Invoke-Native $cmd @('/d', '/c', ('call "{0}" >nul && set' -f $vs.VcVars))
    $environment = @{}
    foreach ($line in ($lines -match '^[^=]+=')) {
        $name, $value = $line -split '=', 2
        $environment[$name] = $value
    }
    if ($environment['VSCMD_ARG_TGT_ARCH'] -ne 'x64') { throw 'vcvars64.bat did not select the x64 toolchain.' }
    return $environment
}

function Get-PortablePerl([switch]$CachedOnly) {
    $perl = Get-ChildItem -LiteralPath (Join-Path $vcpkgDownloads 'tools\perl') -Filter 'perl.exe' -File -Recurse -ErrorAction SilentlyContinue |
        Where-Object { $_.DirectoryName -like '*\perl\bin' } | Select-Object -First 1 -ExpandProperty FullName
    if (-not $perl) {
        $perlRoot = Join-Path $downloads 'strawberry-perl-5.42.0.1'
        $perl = Join-Path $perlRoot 'perl\bin\perl.exe'
        if (-not (Test-Path -LiteralPath $perl -PathType Leaf)) {
            if ($CachedOnly) { return }
            $archive = Get-Archive 'https://github.com/StrawberryPerl/Perl-Dist-Strawberry/releases/download/SP_54201_64bit/strawberry-perl-5.42.0.1-64bit-portable.zip' 'strawberry-perl-5.42.0.1-64bit-portable.zip' 'e78fc86eb76dc34f2fd8a911537b20378e1ce486a3ea1a167001fd040c2468e8db5e711a895314e7ead3511f3caafccc1ffbfd0bd4096c0360d712a9668fe69b'
            New-Item -ItemType Directory -Force -Path $perlRoot | Out-Null
            Invoke-Native $tar @('-xf', $archive, '-C', $perlRoot)
        }
    }
    return (Require-File $perl)
}

function Get-WindowsOpenSslTools {
    $perl = Get-PortablePerl
    $nasm = Get-ChildItem -LiteralPath (Join-Path $vcpkgDownloads 'tools\nasm') -Filter 'nasm.exe' -File -Recurse -ErrorAction SilentlyContinue |
        Select-Object -First 1 -ExpandProperty FullName
    if (-not $nasm) {
        $nasm = Join-Path $downloads 'nasm-2.16.03\nasm.exe'
        if (-not (Test-Path -LiteralPath $nasm -PathType Leaf)) {
            $archive = Get-Archive 'https://www.nasm.us/pub/nasm/releasebuilds/2.16.03/win64/nasm-2.16.03-win64.zip' 'nasm-2.16.03-win64.zip' '22869ceb70ea0e6597fe06abe205b5d5dd66b41fe54dda73d338c488ba6ef13a39158f25b357616bf578752bb112869ef26ad897eb29352e85cf1ecc61a7c07a'
            Invoke-Native $tar @('-xf', $archive, '-C', $downloads)
        }
    }
    return @{ Perl = $perl; Nasm = Require-File $nasm }
}

function Get-AndroidOpenSslShell {
    $gitBin = Join-Path $env:ProgramFiles 'Git\usr\bin'
    $bash = Require-File (Join-Path $gitBin 'bash.exe')
    $perl = Require-File (Join-Path $gitBin 'perl.exe')
    $sh = Require-File (Join-Path $gitBin 'sh.exe')
    Show-Tool 'Android OpenSSL bash' $bash ((Invoke-Native $bash @('--version'))[0])
    Show-Tool 'Android OpenSSL sh' $sh ''
    Show-Tool 'Android OpenSSL Perl' $perl (Invoke-Native $perl @('-e', 'print $^V, chr(10)'))
    $moduleProbe = 'require IPC::Cmd; require ExtUtils::MakeMaker; require Pod::Usage'
    & $perl -e "exit(eval { $moduleProbe; 1 } ? 0 : 1)"
    $moduleRoot = $null
    if ($LASTEXITCODE -ne 0) {
        $portable = Get-PortablePerl -CachedOnly:$CheckOnly
        if ($portable) {
            $moduleRoot = Join-Path (Split-Path -Parent (Split-Path -Parent $portable)) 'lib'
            foreach ($module in @('Locale\Maketext\Simple.pm', 'ExtUtils\MakeMaker.pm', 'Pod\Usage.pm')) {
                $null = Require-File (Join-Path $moduleRoot $module)
            }
            Write-Host "Android OpenSSL supplemental Perl modules: $moduleRoot"
        } else { Write-Host 'Android OpenSSL supplemental Perl modules will be extracted at build time.' }
    }
    return @{ Bash = $bash; Modules = $moduleRoot }
}

function Build-OpenSsl([hashtable]$Info, [string]$Source, [string]$Work, [string]$Prefix) {
    New-Item -ItemType Directory -Path $Work | Out-Null
    Push-Location -LiteralPath $Work
    try {
        if ($Info.Abi) {
            if ($androidShell.Modules) {
                $fallback = New-Item -ItemType Directory -Path (Join-Path $Work 'perl-fallback')
                foreach ($module in @('Locale', 'ExtUtils', 'Pod')) {
                    Copy-Item -LiteralPath (Join-Path $androidShell.Modules $module) -Destination $fallback.FullName -Recurse
                }
            }
            $recipe = Join-Path $Work 'build-openssl.sh'
            $recipeText = @'
set -eu
export PATH=/usr/bin
export ANDROID_NDK_ROOT="$(cygpath -u "$1")"
ndk_bin="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/windows-x86_64/bin"
ndk_make="$ANDROID_NDK_ROOT/prebuilt/windows-x86_64/bin"
# The Windows NDK's extensionless clang wrappers can have CRLF line endings.
# Supply a Unix launcher for the name selected by OpenSSL's Android target.
case "$3" in
    android-arm64) triple=aarch64-linux-android ;;
    android-x86_64) triple=x86_64-linux-android ;;
    *) exit 2 ;;
esac
mkdir tool-bin
printf '#!/bin/sh\nexec clang.exe --target=%s23 "$@"\n' "$triple" > "tool-bin/${triple}23-clang"
chmod +x "tool-bin/${triple}23-clang"
export PATH="$PWD/tool-bin:$ndk_bin:$ndk_make:/usr/bin"
unset CROSS_SYSROOT CROSS_COMPILE CC CXX AR RANLIB CFLAGS CXXFLAGS CPPFLAGS LDFLAGS
unset PERL5OPT PERL5LIB
if [ -d perl-fallback ]; then export PERL5LIB=./perl-fallback; fi
export IRIS_OPENSSL_SOURCE="$(cygpath -u "$2")"
export IRIS_OPENSSL_DRIVE="$(cygpath -m "$2")"
perl "$IRIS_OPENSSL_SOURCE/Configure" "$3" --release no-shared no-module no-tests no-docs no-apps -D__ANDROID_API__=23 -fPIC --prefix="$(cygpath -u "$4")" --libdir=lib
# Native GNU Make needs drive-letter paths for Configure's absolute prerequisites.
perl -pi -e 's{\Q$ENV{IRIS_OPENSSL_SOURCE}/Configurations/\E}{$ENV{IRIS_OPENSSL_DRIVE}/Configurations/}g' Makefile
make SHELL=sh.exe -j"$5" build_libs
make SHELL=sh.exe install_dev
'@
            [IO.File]::WriteAllText($recipe, ($recipeText -replace "`r`n", "`n") + "`n", [Text.Encoding]::ASCII)
            Invoke-Native $androidShell.Bash @('--noprofile', '--norc', './build-openssl.sh', $ndk.Root, $Source, $Info.OpenSsl, $Prefix, $jobs)
        } else {
            $env:Path = "$(Split-Path -Parent $windowsTools.Nasm);$vsPath"
            Invoke-Native $windowsTools.Perl @(
                (Join-Path $Source 'Configure'), $Info.OpenSsl, '--release', 'no-shared', 'no-module', 'no-tests',
                'no-docs', 'no-apps', "--prefix=$Prefix", '--libdir=lib'
            )
            # OpenSSL's static VC target defaults to /MT /Zl. Emit /MD CRT directives.
            $makefile = Join-Path $Work 'makefile'
            $config = [IO.File]::ReadAllText($makefile)
            $staticCrtFlags = '(?m)^(LIB_CFLAGS=(?:[^\r\n]*? )?)/MT /Zl\b'
            if ($config -notmatch $staticCrtFlags) {
                throw "Cannot locate OpenSSL static CRT flags in $makefile"
            }
            $config = $config -replace $staticCrtFlags, '${1}/MD'
            [IO.File]::WriteAllText($makefile, $config, [Text.Encoding]::ASCII)
            Invoke-Native $vs.NMake @('/nologo', 'install_dev')
        }
    } finally {
        Pop-Location
        $env:Path = $vsPath
    }
}

function Assert-CMakeEntry([string]$CacheText, [string]$Name, [string]$Path) {
    $expected = [regex]::Escape(($Path -replace '\\', '/'))
    if ($CacheText -notmatch "(?m)^${Name}:[^=]+=$expected\r?$") { throw "CMake did not select $Name=$Path." }
}

function Build-Libtorrent([hashtable]$Info, [string]$Work, [string]$OpenSsl, [string]$Install) {
    $ssl = Require-File (Join-Path $OpenSsl "lib\$($Info.Libraries[1])")
    $crypto = Require-File (Join-Path $OpenSsl "lib\$($Info.Libraries[2])")
    $include = Join-Path $OpenSsl 'include'
    # FindOpenSSL's MSVC branch resolves SSL_EAY/LIB_EAY even with OPENSSL_*_LIBRARY set.
    $cmakeArgs = @(
        '-G', 'Ninja', '-S', $torrentSource, '-B', $Work, "-DCMAKE_MAKE_PROGRAM:FILEPATH=$($vs.Ninja)",
        '-DBUILD_SHARED_LIBS=OFF', '-DCMAKE_BUILD_TYPE=Release', '-DCMAKE_CXX_STANDARD=17',
        '-Dencryption=ON', '-Ddeprecated-functions=ON', '-Dgnutls=OFF', '-Dstatic_runtime=OFF',
        '-Dbuild_tests=OFF', '-Dbuild_examples=OFF', '-Dbuild_tools=OFF', '-Dpython-bindings=OFF',
        '-DCMAKE_EXPORT_COMPILE_COMMANDS=ON', '-DCMAKE_FIND_PACKAGE_PREFER_CONFIG=OFF',
        '-DBoost_NO_BOOST_CMAKE=ON', "-DBOOST_ROOT:PATH=$boostSource", "-DBoost_INCLUDE_DIR:PATH=$boostSource",
        "-DOPENSSL_ROOT_DIR:PATH=$OpenSsl", '-DOPENSSL_USE_STATIC_LIBS=ON', '-DCMAKE_REQUIRE_FIND_PACKAGE_OpenSSL=ON',
        "-DOPENSSL_INCLUDE_DIR:PATH=$include", "-DOPENSSL_SSL_LIBRARY:FILEPATH=$ssl", "-DOPENSSL_CRYPTO_LIBRARY:FILEPATH=$crypto",
        "-DCMAKE_INSTALL_PREFIX:PATH=$Install", '-DCMAKE_INSTALL_LIBDIR=lib'
    )
    if ($Info.Abi) {
        $cmakeArgs += @(
            "-DCMAKE_TOOLCHAIN_FILE:FILEPATH=$($ndk.Toolchain)", "-DANDROID_ABI=$($Info.Abi)",
            '-DANDROID_PLATFORM=android-23', '-DANDROID_STL=c++_static', '-DCMAKE_POSITION_INDEPENDENT_CODE=ON'
        )
    } else {
        $cmakeArgs += @(
            '-DCMAKE_MSVC_RUNTIME_LIBRARY=MultiThreadedDLL', '-DOPENSSL_MSVC_STATIC_RT=OFF',
            "-DSSL_EAY_RELEASE:FILEPATH=$ssl", "-DLIB_EAY_RELEASE:FILEPATH=$crypto",
            "-DSSL_EAY_DEBUG:FILEPATH=$ssl", "-DLIB_EAY_DEBUG:FILEPATH=$crypto"
        )
    }
    Invoke-Native $vs.CMake $cmakeArgs
    $cache = Get-Content -LiteralPath (Join-Path $Work 'CMakeCache.txt') -Raw
    Assert-CMakeEntry $cache 'Boost_INCLUDE_DIR' $boostSource
    Assert-CMakeEntry $cache 'OPENSSL_INCLUDE_DIR' $include
    Assert-CMakeEntry $cache 'OPENSSL_SSL_LIBRARY' $ssl
    Assert-CMakeEntry $cache 'OPENSSL_CRYPTO_LIBRARY' $crypto
    $commands = Get-Content -LiteralPath (Join-Path $Work 'compile_commands.json') -Raw
    if ($commands -notmatch '[-/]DTORRENT_USE_OPENSSL\b') { throw "OpenSSL HTTPS support is missing from $Work." }
    Invoke-Native $vs.CMake @('--build', $Work, '--target', 'torrent-rasterbar', '--parallel', $jobs)
    Invoke-Native $vs.CMake @('--install', $Work)
}

function Assert-WindowsRuntime([string]$Library) {
    $directives = Invoke-Native $vs.Dumpbin @('/nologo', '/directives', $Library) | Out-String
    if ($directives -notmatch '/DEFAULTLIB:"?MSVCRT(?:\.lib)?"?(?=\s|$)' -or
        $directives -match '/DEFAULTLIB:"?(?:MSVCRTD|LIBCMTD?)(?:\.lib)?"?(?=\s|$)') {
        throw "Expected only the release dynamic MSVC CRT in $Library."
    }
}

function Test-OpenSslInstall([string]$Prefix, [string[]]$Libraries) {
    $version = Join-Path $Prefix 'include\openssl\opensslv.h'
    foreach ($name in @('include\openssl\configuration.h', 'include\openssl\ssl.h', "lib\$($Libraries[1])", "lib\$($Libraries[2])")) {
        $file = Get-Item -LiteralPath (Join-Path $Prefix $name) -ErrorAction SilentlyContinue
        if (-not $file -or $file.PSIsContainer -or $file.Length -eq 0) { return $false }
    }
    return ((Test-Path -LiteralPath $version -PathType Leaf) -and
        (Get-Content -LiteralPath $version -Raw) -match '(?m)^#\s*define OPENSSL_VERSION_STR\s+"3\.4\.1"\s*$')
}

function Prepare-OpenSsl([string]$Target, [string]$Work) {
    $info = $targetInfo[$Target]
    $prefix = Join-Path $sslRoot $Target
    if (-not $Force -and (Test-OpenSslInstall $prefix $info.Libraries)) {
        Write-Host "Reusing OpenSSL for $Target at $prefix"
        return $prefix
    }
    $staged = Join-Path $Work 'openssl-install'
    if (-not $Force) {
        foreach ($previous in (Get-ChildItem -LiteralPath $buildRoot -Directory | Where-Object Name -Match '^[0-9a-f]{32}$' | Sort-Object LastWriteTime -Descending)) {
            $candidate = Join-Path $previous.FullName "$Target\openssl-install"
            if ($candidate -eq $staged -or -not (Test-OpenSslInstall $candidate $info.Libraries)) { continue }
            Write-Host "Reusing OpenSSL for $Target from $candidate"
            Copy-Item -LiteralPath $candidate -Destination $staged -Recurse
            break
        }
    }
    if (-not (Test-Path -LiteralPath $staged -PathType Container)) {
        $sslSource = Get-Source 'https://github.com/openssl/openssl/releases/download/openssl-3.4.1/openssl-3.4.1.tar.gz' 'openssl-3.4.1' '002a2d6b30b58bf4bea46c43bdd96365aaf8daa6c428782aa4feee06da197df3'
        if ($info.Abi) { $androidShell = Get-AndroidOpenSslShell } else { $windowsTools = Get-WindowsOpenSslTools }
        Build-OpenSsl $info $sslSource (Join-Path $Work 'openssl') $staged | Out-Host
    }
    if (-not (Test-OpenSslInstall $staged $info.Libraries)) { throw "Incomplete OpenSSL 3.4.1 installation at $staged." }
    if (-not $info.Abi) { $info.Libraries[1..2] | ForEach-Object { Assert-WindowsRuntime (Join-Path $staged "lib\$_") } }
    New-Item -ItemType Directory -Force -Path $sslRoot | Out-Null
    if (Test-Path -LiteralPath $prefix) { Move-Item -LiteralPath $prefix -Destination (Join-Path $Work 'openssl-install-previous') }
    Move-Item -LiteralPath $staged -Destination $prefix
    return $prefix
}

function Publish-Cache([string[]]$BuiltTargets) {
    $includeRoot = Join-Path $CacheRoot 'include'
    New-Item -ItemType Directory -Force -Path $includeRoot | Out-Null
    if (Test-Path -LiteralPath $readyFile -PathType Leaf) { Remove-Item -LiteralPath $readyFile }
    $firstInstall = Join-Path $runRoot "$($BuiltTargets[0])\install"
    Copy-Item -LiteralPath (Join-Path $firstInstall 'include\libtorrent') -Destination $includeRoot -Recurse -Force
    Copy-Item -LiteralPath (Join-Path $boostSource 'boost') -Destination $includeRoot -Recurse -Force
    foreach ($target in $BuiltTargets) {
        $work = Join-Path $runRoot $target
        $targetInclude = Join-Path $includeRoot $target
        $targetLib = Join-Path $CacheRoot "lib\$target"
        New-Item -ItemType Directory -Force -Path $targetInclude, $targetLib | Out-Null
        $sslInstall = Join-Path $sslRoot $target
        Copy-Item -LiteralPath (Join-Path $sslInstall 'include\openssl') -Destination $targetInclude -Recurse -Force
        $lib, $ssl, $crypto = $targetInfo[$target].Libraries
        Copy-Item -LiteralPath @(
            (Join-Path $work "install\lib\$lib")
            (Join-Path $sslInstall "lib\$ssl")
            (Join-Path $sslInstall "lib\$crypto")
        ) -Destination $targetLib -Force
    }
    $Targets | Where-Object { -not (Test-TargetCache $_) } | ForEach-Object { throw "Export verification failed for $_ under $CacheRoot." }
    $summary = @('libtorrent=2.0.11', 'boost=1.86.0', 'openssl=3.4.1', "built_at_utc=$([DateTime]::UtcNow.ToString('o'))")
    foreach ($target in ($targetInfo.Keys | Sort-Object)) {
        if (-not (Test-TargetCache $target)) { continue }
        foreach ($lib in $targetInfo[$target].Libraries) {
            $size = (Get-Item -LiteralPath (Join-Path $CacheRoot "lib\$target\$lib")).Length
            $summary += "$target/$lib=$size"
        }
    }
    $tempMarker = "$readyFile.partial"
    [IO.File]::WriteAllLines($tempMarker, [string[]]$summary, [Text.Encoding]::ASCII)
    Move-Item -LiteralPath $tempMarker -Destination $readyFile -Force
    $summary | Write-Host
}

$buildTargets = @(Get-BuildTargets)
if (-not $CheckOnly -and $buildTargets.Count -eq 0) {
    Write-Host "libtorrent 2.0.11 cache hit (0s): $($Targets -join ', ') at $CacheRoot"
    exit 0
}

$vs = Get-VsTools
$ndk = if ($CheckOnly -or ($buildTargets | Where-Object { $targetInfo[$_].Abi })) { Get-NdkTools }
$portPath = Join-Path $vs.VcpkgRoot 'ports\openssl\vcpkg.json'
$portVersion = 'unavailable (port manifest absent)'
if (Test-Path -LiteralPath $portPath -PathType Leaf) {
    $port = Get-Content -LiteralPath $portPath -Raw | ConvertFrom-Json
    $portVersion = (@($port.version, $port.'version-semver', $port.'version-string', $port.'version-date') | Where-Object { $_ }) -join ', '
}
if ($CheckOnly) {
    Write-Host "VS 2022 BuildTools $($vs.Version): $($vs.Root)"
    $vcvarsEnvironment = Get-VsEnvironment
    Show-Tool 'vcvars64' $vs.VcVars "MSVC $($vs.Msvc) ($($vcvarsEnvironment['VSCMD_ARG_TGT_ARCH']))"
    Show-Tool 'cl' $vs.Cl (Get-Item -LiteralPath $vs.Cl).VersionInfo.FileVersion
    Show-Tool 'dumpbin' $vs.Dumpbin (Get-Item -LiteralPath $vs.Dumpbin).VersionInfo.FileVersion
    Show-Tool 'cmake' $vs.CMake ((Invoke-Native $vs.CMake @('--version'))[0] -replace '^cmake version ', '')
    Show-Tool 'ninja' $vs.Ninja (Invoke-Native $vs.Ninja @('--version'))
    Show-Tool 'vcpkg' $vs.Vcpkg ((Invoke-Native $vs.Vcpkg @('version'))[0] -replace '^vcpkg package management program version ', '')
    Show-Tool 'Android NDK' $ndk.Root '27.3.13750724'
    Show-Tool 'android.toolchain.cmake' $ndk.Toolchain ''
    Show-Tool 'clang++' $ndk.Clang ((Invoke-Native $ndk.Clang @('--version'))[0])
    Show-Tool 'llvm-ar' $ndk.Ar ''
    Show-Tool 'llvm-readelf' $ndk.ReadElf ((Invoke-Native $ndk.ReadElf @('--version'))[1])
    Show-Tool 'make' $ndk.Make ((Invoke-Native $ndk.Make @('--version'))[0])
    foreach ($tool in @($tar, $curl)) { $null = Require-File $tool }
    Write-Host "VS vcpkg OpenSSL port: $portVersion ($portPath)"
    Write-Host "OpenSSL 3.4.1 official source: VC-WIN64A /MD + nmake (cached tools or portable Strawberry Perl and NASM)."
    $null = Get-AndroidOpenSslShell
    Write-Host "Android OpenSSL 3.4.1: Git for Windows and NDK make, API 23. OpenSSL cache: $sslRoot"
    Write-Host "VCPKG_DOWNLOADS=$vcpkgDownloads"
    Write-Host "VCPKG_DEFAULT_BINARY_CACHE=$vcpkgBinaryCache"
    Write-Host "Boost 1.86.0 header-only and libtorrent 2.0.11 download cache: $downloads"
    Write-Host "Cache root: $CacheRoot; marker present: $(Test-Path -LiteralPath $readyFile -PathType Leaf)"
    foreach ($target in $Targets) { Write-Host "${target}: $(if ($target -in $buildTargets) { 'build required' } else { 'ready' })" }
    exit 0
}

$null = Require-File $tar
$null = Require-File $curl
New-Item -ItemType Directory -Force -Path $buildRoot | Out-Null
$lockPath = Join-Path $buildRoot 'prepare.lock'
try {
    $lock = [IO.File]::Open($lockPath, [IO.FileMode]::OpenOrCreate, [IO.FileAccess]::ReadWrite, [IO.FileShare]::None)
} catch [IO.IOException] {
    throw "Cannot acquire $lockPath. Wait for the active preparation to finish or check access. $_"
}
$savedEnvironment = [Environment]::GetEnvironmentVariables('Process')
try {
    $buildTargets = @(Get-BuildTargets)
    if ($buildTargets.Count -eq 0) { Write-Host "libtorrent 2.0.11 cache hit (0s): $CacheRoot"; exit 0 }
    $runRoot = Join-Path $buildRoot ([guid]::NewGuid().ToString('N'))
    $sourceRoot = Join-Path $buildRoot 'sources'
    New-Item -ItemType Directory -Force -Path $runRoot, $sourceRoot, $downloads, $vcpkgDownloads, $vcpkgBinaryCache | Out-Null
    Write-Host "Build workspace: $runRoot"
    Write-Host "VS vcpkg OpenSSL port: $portVersion; OpenSSL 3.4.1 cache: $sslRoot"
    $env:VCPKG_DOWNLOADS = $vcpkgDownloads
    $env:VCPKG_DEFAULT_BINARY_CACHE = $vcpkgBinaryCache
    $jobs = [string][Math]::Max(1, [Environment]::ProcessorCount)
    $boostSource = Get-Source 'https://archives.boost.io/release/1.86.0/source/boost_1_86_0.tar.gz' 'boost_1_86_0' '2575e74ffc3ef1cd0babac2c1ee8bdb5782a0ee672b1912da40e5b4b591ca01f'
    $torrentSource = Get-Source 'https://github.com/arvidn/libtorrent/releases/download/v2.0.11/libtorrent-rasterbar-2.0.11.tar.gz' 'libtorrent-rasterbar-2.0.11'
    if (-not (Select-String -LiteralPath (Join-Path $boostSource 'boost\version.hpp') -Pattern '^#define BOOST_VERSION 108600\s*$' -Quiet)) { throw "Boost 1.86.0 expected at $boostSource." }
    $env:Path = "$system32;$env:SystemRoot"
    $savedClangPath = $env:Path
    if ('x86_64-pc-windows-msvc' -in $buildTargets) {
        $vcvarsEnvironment = Get-VsEnvironment
        foreach ($key in $vcvarsEnvironment.Keys) {
            [Environment]::SetEnvironmentVariable($key, $vcvarsEnvironment[$key], 'Process')
        }
    }
    $vsPath = $env:Path
    foreach ($target in $buildTargets) {
        Write-Host "Building $target"
        $info = $targetInfo[$target]
        $work = Join-Path $runRoot $target
        New-Item -ItemType Directory -Path $work | Out-Null
        $sslInstall = Prepare-OpenSsl $target $work
        $ltInstall = Join-Path $work 'install'
        if ($info.Abi) { $env:Path = $savedClangPath } else { $env:Path = $vsPath }
        Build-Libtorrent $info (Join-Path $work 'libtorrent') $sslInstall $ltInstall
        $torrentLibrary = Require-File (Join-Path $ltInstall "lib\$($info.Libraries[0])")
        if (-not $info.Abi) { Assert-WindowsRuntime $torrentLibrary }
    }
    Publish-Cache $buildTargets
    Write-Host "Ready: $readyFile"
} finally {
    foreach ($key in [Environment]::GetEnvironmentVariables('Process').Keys) {
        if (-not $savedEnvironment.ContainsKey($key)) { [Environment]::SetEnvironmentVariable($key, $null, 'Process') }
    }
    foreach ($key in $savedEnvironment.Keys) { [Environment]::SetEnvironmentVariable($key, $savedEnvironment[$key], 'Process') }
    $lock.Dispose()
}
