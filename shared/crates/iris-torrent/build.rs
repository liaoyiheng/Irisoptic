use std::{env, path::PathBuf};

const ANDROID_API: &str = "23";

fn main() {
    println!("cargo:rerun-if-env-changed=IRIS_LIBTORRENT_DIR");
    let root = env::var_os("IRIS_LIBTORRENT_DIR")
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from("D:/Dev/Caches/iris-native/libtorrent-2.0.11"));
    let target = env::var("TARGET").unwrap();
    let windows = match target.as_str() {
        "x86_64-pc-windows-msvc" => true,
        "aarch64-linux-android" | "x86_64-linux-android" => false,
        _ => panic!("No verified libtorrent cache for {target}"),
    };
    let include = root.join("include");
    let libs = root.join("lib").join(&target);
    for header in [
        "libtorrent/version.hpp",
        "boost/version.hpp",
        &format!("{target}/openssl/ssl.h"),
    ] {
        assert!(
            include.join(header).is_file(),
            "Missing {header} in {}",
            include.display()
        );
    }
    for header in [
        "android_ifaddrs.hpp",
        "shim.h",
        "shim_internal.hpp",
        "shim_listen.hpp",
        "ring_disk.hpp",
        "ring_disk_state.hpp",
    ] {
        println!("cargo:rerun-if-changed=src/{header}");
    }
    println!(
        "cargo:rerun-if-changed={}",
        root.join(".ready-v2.0.11").display()
    );
    let mut build = cc::Build::new();
    if env::var_os("CARGO_FEATURE_QA_OBSERVE").is_some() {
        assert_eq!(env::var("PROFILE").unwrap(), "debug", "QA requires Debug");
        build.define("IRIS_LT_QA", "1");
        println!("cargo:rerun-if-changed=src/qa_observer.hpp");
        println!("cargo:rerun-if-changed=src/qa_fields.inc");
        // Single key order shared with the private C++ snapshot callback.
        let fields = std::fs::read_to_string("src/qa_fields.inc").unwrap();
        let keys = fields.lines().map(|line| {
            let key = line.strip_prefix("FIELD(").unwrap().strip_suffix(')').unwrap();
            format!("{key:?},")
        }).collect::<String>();
        let out = PathBuf::from(env::var_os("OUT_DIR").unwrap());
        std::fs::write(out.join("qa_keys.rs"), format!("&[{keys}]")).unwrap();
    }
    build
        .cpp(true)
        .std("c++17")
        .cpp_link_stdlib(None)
        .include(&include)
        .include(include.join(&target));
    sources(&mut build);
    if windows {
        windows_flags(&mut build);
    } else {
        build
            .define("_FILE_OFFSET_BITS", "64")
            .flag("-fexceptions")
            .flag("-pthread")
            .flag("-fvisibility=hidden")
            .flag(format!("--target={target}{ANDROID_API}"));
    }
    build.compile("iris_lt");
    link(&build, &libs, &target, windows);
}

fn sources(build: &mut cc::Build) {
    for name in [
        "shim",
        "shim_config",
        "shim_window",
        "shim_session",
        "ring_disk",
        "ring_disk_state",
    ] {
        println!("cargo:rerun-if-changed=src/{name}.cpp");
        build.file(format!("src/{name}.cpp"));
    }
    for name in [
        "NDEBUG",
        "BOOST_ALL_NO_LIB",
        "BOOST_ASIO_ENABLE_CANCELIO",
        "BOOST_ASIO_HAS_STD_CHRONO",
        "BOOST_ASIO_NO_DEPRECATED",
        "BOOST_EXCEPTION_DISABLE",
        "OPENSSL_NO_SSL2",
        "TORRENT_SSL_PEERS",
        "TORRENT_USE_LIBCRYPTO",
        "TORRENT_USE_OPENSSL",
    ] {
        build.define(name, None);
    }
}

fn windows_flags(build: &mut cc::Build) {
    build
        .static_crt(false)
        .define("WIN32_LEAN_AND_MEAN", None)
        .define("_WIN32_WINNT", "0x0A00")
        .define("_CRT_SECURE_NO_DEPRECATE", None)
        .define("_SCL_SECURE_NO_DEPRECATE", None);
    for flag in [
        "/EHsc",
        "/bigobj",
        "/permissive-",
        "/utf-8",
        "/Zc:__cplusplus",
    ] {
        build.flag(flag);
    }
}

fn link(build: &cc::Build, libs: &std::path::Path, target: &str, windows: bool) {
    println!("cargo:rustc-link-search=native={}", libs.display());
    let archives = if windows {
        ["torrent-rasterbar", "libssl", "libcrypto"]
    } else {
        ["torrent-rasterbar", "ssl", "crypto"]
    };
    for name in archives {
        let file = if windows {
            format!("{name}.lib")
        } else {
            format!("lib{name}.a")
        };
        assert!(
            libs.join(&file).is_file(),
            "Missing {file} in {}",
            libs.display()
        );
        println!("cargo:rustc-link-lib=static={name}");
    }
    if windows {
        for name in [
            "ws2_32", "crypt32", "advapi32", "bcrypt", "iphlpapi", "user32", "shell32", "mswsock",
        ] {
            println!("cargo:rustc-link-lib={name}");
        }
    } else {
        let compiler = build.get_compiler();
        let ndk = compiler.path().parent().unwrap().parent().unwrap();
        let runtime = ndk.join("sysroot/usr/lib").join(target);
        // Keep clang's search order. The C++ archive directory also contains
        // libc.a, libm.a and libdl.a, which must not be bundled into the JNI library.
        let stubs = runtime.join(ANDROID_API);
        assert!(stubs.join("libc.so").is_file(), "Missing Android API stubs");
        println!("cargo:rustc-link-search=native={}", stubs.display());
        println!("cargo:rustc-link-search=native={}", runtime.display());
        println!("cargo:rustc-link-lib=static=c++_static");
        println!("cargo:rustc-link-lib=static=c++abi");
        println!("cargo:rustc-link-lib=log");
        println!("cargo:rustc-link-lib=dl");
    }
}
