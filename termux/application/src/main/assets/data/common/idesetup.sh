#!/bin/bash

set -eu

Color_Off='\033[0m'
Red='\033[0;31m'
Green='\033[0;32m'
Blue='\033[0;34m'
Orange="\e[38;5;208m"

yes='^[Yy][Ee]?[Ss]?$'

# Defualt values
arch=$(uname -m)
install_dir=$HOME
sdkver_org=34.0.4
with_cmdline=true
assume_yes=false
manifest="https://raw.githubusercontent.com/AndroidIDEOfficial/androidide-tools/main/manifest.json"
pkgm="pkg"
pkg_curl="libcurl"
pkgs="jq tar"
jdk_version="17"

print_info() {
  # shellcheck disable=SC2059
  printf "${Blue}$1$Color_Off\n"
}

print_err() {
  # shellcheck disable=SC2059
  printf "${Red}$1$Color_Off\n"
}

print_warn() {
  # shellcheck disable=SC2059
  printf "${Orange}$1$Color_Off\n"
}

print_success() {
  # shellcheck disable=SC2059
  printf "${Green}$1$Color_Off\n"
}

is_yes() {

  msg=$1

  printf "%s ([y]es/[n]o): " "$msg"

  if [ "$assume_yes" == "true" ]; then
    ans="y"
    echo $ans
  else
    read -r ans
  fi

  if [[ "$ans" =~ $yes ]]; then
    return 0
  fi

  return 1
}

check_arg_value() {
  option_name="$1"
  arg_value="$2"
  if [[ -z "$arg_value" ]]; then
    print_err "No value provided for $option_name!" >&2
    exit 1
  fi
}

check_command_exists() {
  if command -v "$1" &>/dev/null; then
    return
  else
    print_err "Command '$1' not found!"
    exit 1
  fi
}

# shellcheck disable=SC2068
install_packages() {
  if [ "$assume_yes" == "true" ]; then
    $pkgm install $@ -y
  else
    $pkgm install $@
  fi
}

setup_termux_repository() {
  print_warn "The AndroidIDE package repository is unavailable. Using the official Termux repository instead."

  prefix="${PREFIX:-$SYSROOT}"
  mkdir -p "$prefix/etc/apt/sources.list.d"
  printf 'deb https://packages.termux.dev/apt/termux-main stable main\n' \
    >"$prefix/etc/apt/sources.list.d/termux-official.list"

  for f in "$prefix/etc/apt/sources.list" "$prefix"/etc/apt/sources.list.d/*.list; do
    [ -f "$f" ] || continue
    sed -i 's|^[[:space:]]*deb .*packages.androidide.com|# &|' "$f" || true
  done

  key="$prefix/etc/apt/trusted.gpg.d/termux-autobuilds.asc"
  if [ ! -e "$key" ]; then
    cat >"$key" <<'TERMUX_KEY'
-----BEGIN PGP PUBLIC KEY BLOCK-----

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
k0TSR5Jqu26LEA==
=4biq
-----END PGP PUBLIC KEY BLOCK-----
TERMUX_KEY
  fi
}

print_help() {
  echo "AndroidIDE build tools installer"
  echo "This script helps you easily install build tools in AndroidIDE."
  echo ""
  echo "Usage:"
  echo "${0} -s 34.0.4 -c -j 17"
  echo "This will install Android SDK 34.0.4 with command line tools and JDK 17."
  echo ""
  echo "Options :"
  echo "-i   Set the installation directory. Defaults to \$HOME."
  echo "-s   Android SDK version to download."
  echo "-c   Download Android SDK with command line tools."
  echo "-m   Manifest file URL. Defaults to 'manifest.json' in 'androidide-tools' GitHub repository."
  echo "-j   OpenJDK version to install. Values can be '17' or '21'"
  echo "-g   Install package: 'git'."
  echo "-o   Install package: 'git'."
  echo "-y   Assume \"yes\" as answer to all prompts and run non-interactively."
  echo ""
  echo "For testing purposes:"
  echo "-a   CPU architecture. Extracted using 'uname -m' by default."
  echo "-p   Package manager. Defaults to 'pkg'."
  echo "-l   Name of curl package that will be installed before starting installation process. Defaults to 'libcurl'."
  echo ""
  echo "-h   Prints this message."
}

download_and_extract() {
  # Display name to use in print messages
  name=$1

  # URL to download from
  url=$2

  # Directory in which the downloaded archive will be extracted
  dir=$3

  # Destination path for downloading the file
  dest=$4

  if [ ! -d "$dir" ]; then
    mkdir -p "$dir"
  fi

  cd "$dir"

  do_download=true
  if [ -f "$dest" ]; then
    name=$(basename "$dest")
    print_info "File ${name} already exists."
    if is_yes "Do you want to skip the download process?"; then
      do_download=false
    fi
    echo ""
  fi

  if [ "$do_download" = "true" ]; then
    print_info "Downloading $name..."
    curl -L -o "$dest" "$url" --http1.1
    print_success "$name has been downloaded."
    echo ""
  fi

  if [ ! -f "$dest" ]; then
    print_err "The downloaded file $name does not exist. Cannot proceed..."
    exit 1
  fi

  # Extract the downloaded archive
  print_info "Extracting downloaded archive..."
  tar xvJf "$dest" && print_info "Extracted successfully"

  echo ""

  # Delete the downloaded file
  rm -vf "$dest"

  # cd into the previous working directory
  cd -
}

download_comp() {
  nm=$1
  jq_query=$2
  mdir=$3
  dname=$4

  # Extract the Android SDK URL
  print_info "Extracting URL for $nm from manifest..."
  url=$(jq -r "${jq_query}" "$downloaded_manifest")
  print_success "Found URL: $url"
  echo ""

  # Download and extract the Android SDK build tools
  download_and_extract "$nm" "$url" "$mdir" "$mdir/$dname.tar.xz"
}

## NOTE!
## When adding more installation configuration arguments,
# add them in com.itsaky.andridide.models.IdeSetupArgument as well
while [ $# -gt 0 ]; do
  case $1 in
  -c | --with-cmdline-tools)
    shift
    with_cmdline=false
    ;;
  -g | --with-git)
    shift
    pkgs+=" git"
    ;;
  -o | --with-openssh)
    shift
    pkgs+=" openssh"
    ;;
  -y | --assume-yes)
    shift
    assume_yes=true
    ;;
  -i | --install-dir)
    shift
    check_arg_value "--install-dir" "${1:-}"
    install_dir="$1"
    ;;
  -m | --manifest)
    shift
    check_arg_value "--manifest" "${1:-}"
    manifest="$1"
    ;;
  -s | --sdk)
    shift
    check_arg_value "--sdk" "${1:-}"
    sdkver_org="$1"
    ;;
  -j | --jdk)
    shift
    check_arg_value "--jdk" "${1:-}"
    jdk_version="$1"
    ;;
  -a | --arch)
    shift
    check_arg_value "--arch" "${1:-}"
    arch="$1"
    ;;
  -p | --package-manager)
    shift
    check_arg_value "--package-manager" "${1:-}"
    pkgm="$1"
    ;;
  -l | --curl)
    shift
    check_arg_value "--curl" "${1:-}"
    pkg_curl="$1"
    ;;
  -h | --help)
    print_help
    exit 0
    ;;
  -*)
    echo "Invalid option: $1" >&2
    exit 1
    ;;
  *) break ;;
  esac
  shift
done

if [ "$arch" = "armv7l" ]; then
  arch="arm"
fi

# 64-bit CPU in 32-bit mode
if [ "$arch" = "armv8l" ]; then
  arch="arm"
fi

check_command_exists "$pkgm"

if [ "$jdk_version" == "21" ]; then
  print_warn "OpenJDK 21 support in AndroidIDE is experimental. It may or may not work properly."
  print_warn "Also, OpenJDK 21 is only supported in Gradle v8.4 and newer. Older versions of Gradle will NOT work!"
  if ! is_yes "Do you still want to install OpenJDK 21?"; then
    jdk_version="17"
    print_info "OpenJDK version has been reset to '17'"
  fi
fi

if [ "$jdk_version" != "17" ] && [ "$jdk_version" != "21" ]; then
  print_err "Invalid JDK version '$jdk_version'. Value can be '17' or '21'."
  exit 1
fi

sdk_version="_${sdkver_org//'.'/'_'}"

pkgs+=" $pkg_curl"

echo "------------------------------------------"
echo "Installation directory    : ${install_dir}"
echo "SDK version               : ${sdkver_org}"
echo "JDK version               : ${jdk_version}"
echo "With command line tools   : ${with_cmdline}"
echo "Extra packages            : ${pkgs}"
echo "CPU architecture          : ${arch}"
echo "------------------------------------------"

if ! is_yes "Confirm configuration"; then
  print_err "Aborting..."
  exit 1
fi

if [ ! -f "$install_dir" ]; then
  print_info "Installation directory does not exist. Creating directory..."
  mkdir -p "$install_dir"
fi

if [ ! command -v "$pkgm" ] &>/dev/null; then
  print_err "'$pkgm' command not found. Try installing 'termux-tools' and 'apt'."
  exit 1
fi

# Update repositories and packages
print_info "Update packages..."

if ! $pkgm update; then
  setup_termux_repository
  $pkgm update
fi
if [ "$assume_yes" == "true" ]; then
  $pkgm upgrade -y
else
  $pkgm upgrade
fi

# Install required packages
print_info "Installing required packages.."
# shellcheck disable=SC2086
install_packages $pkgs && print_success "Packages installed"
echo ""

# Download the manifest.json file
print_info "Downloading manifest file..."
downloaded_manifest="$install_dir/manifest.json"
curl -L -o "$downloaded_manifest" "$manifest" && print_success "Manifest file downloaded"
echo ""

# Install the Android SDK
download_comp "Android SDK" ".android_sdk" "$install_dir" "android-sdk"

# Install build tools
download_comp "Android SDK Build Tools" ".build_tools | .${arch} | .${sdk_version}" "$install_dir/android-sdk" "android-sdk-build-tools"

# Install platform tools
download_comp "Android SDK Platform Tools" ".platform_tools | .${arch} | .${sdk_version}" "$install_dir/android-sdk" "android-sdk-platform-tools"

if [ "$with_cmdline" = true ]; then
  # Install the Command Line tools
  download_comp "Command-line tools" ".cmdline_tools" "$install_dir/android-sdk" "cmdline-tools"
fi

# Install JDK
print_info "Installing package: 'openjdk-$jdk_version'"
install_packages "openjdk-$jdk_version" && print_info "JDK $jdk_version has been installed."

jdk_dir="$SYSROOT/opt/openjdk"
if [ ! -e "$jdk_dir" ]; then
  for candidate in "$SYSROOT/lib/jvm/java-$jdk_version-openjdk" "$SYSROOT/lib/jvm/openjdk-$jdk_version"; do
    if [ -d "$candidate" ]; then
      ln -sfn "$candidate" "$jdk_dir"
      break
    fi
  done
fi

print_info "Updating ide-environment.properties..."
print_info "JAVA_HOME=$jdk_dir"
echo ""
props_dir="$SYSROOT/etc"
props="$props_dir/ide-environment.properties"

if [ ! -d "$props_dir" ]; then
  mkdir -p "$props_dir"
fi

if [ ! -e "$props" ]; then
  printf "JAVA_HOME=%s" "$jdk_dir" >"$props" && print_success "Properties file updated successfully!"
else
  if is_yes "$props file already exists. Would you like to overwrite it?"; then
    printf "JAVA_HOME=%s" "$jdk_dir" >"$props" && print_success "Properties file updated successfully!"
  else
    print_err "Manually edit $SYSROOT/etc/ide-environment.properties file and set JAVA_HOME and ANDROID_SDK_ROOT."
  fi
fi

rm -vf "$downloaded_manifest"
print_success "Downloads completed. You are ready to go!"
