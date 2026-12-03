#!/usr/bin/env bash
# Command-line controller for Daikin BRP072C Wi-Fi adapters (local HTTPS API).
#
#   export DAIKIN_IP=192.168.x.x          # adapter's IP on your network
#   ./daikin.sh register <KEY>            # once: KEY is printed on the adapter sticker
#   ./daikin.sh status | on | off | temp <N> | mode <auto|cool|dry|heat|fan> | fan <auto|silent|1-5> | swing <0-3>
#
# Copyright (c) 2026 Mohamed Samshad. All rights reserved. See LICENSE and USAGE_POLICY.md.
set -euo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
IP="${DAIKIN_IP:?Set DAIKIN_IP to your adapter IP address}"
CONF_DIR="${XDG_CONFIG_HOME:-$HOME/.config}/daikin-control"
UUID_FILE="$CONF_DIR/uuid-$IP"
export OPENSSL_CONF="$DIR/openssl-legacy.cnf"   # adapter needs legacy TLS renegotiation

req() { curl -sk -m8 -H "X-Daikin-uuid: $UUID" "https://$IP/$1"; }
get() { echo "$2" | tr ',' '\n' | sed -n "s/^$1=//p"; }

if [ "${1:-}" = "register" ]; then
  KEY="${2:?usage: $0 register <KEY from adapter sticker>}"
  mkdir -p "$CONF_DIR"
  UUID="$(cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen)"; UUID="${UUID//-/}"
  r="$(req "common/register_terminal?key=$KEY")"
  [[ "$r" == ret=OK* ]] || { echo "Registration failed: ${r:-no reply}"; exit 1; }
  echo "$UUID" > "$UUID_FILE"; chmod 600 "$UUID_FILE"
  echo "Registered. Client id saved to $UUID_FILE"; exit 0
fi
[ -f "$UUID_FILE" ] || { echo "Not registered yet: run '$0 register <KEY>' first"; exit 1; }
UUID="$(cat "$UUID_FILE")"

ctrl="$(req aircon/get_control_info)"
pow=$(get pow "$ctrl"); mode=$(get mode "$ctrl"); stemp=$(get stemp "$ctrl")
shum=$(get shum "$ctrl"); f_rate=$(get f_rate "$ctrl"); f_dir=$(get f_dir "$ctrl")

send() {
  local r; r="$(req "aircon/set_control_info?pow=$pow&mode=$mode&stemp=$stemp&shum=$shum&f_rate=$f_rate&f_dir=$f_dir")"
  echo "set -> $r"
}

case "${1:-status}" in
  status)
    sens="$(req aircon/get_sensor_info)"
    declare -A M=([0]=auto [1]=auto [7]=auto [2]=dry [3]=cool [4]=heat [6]=fan)
    echo "Power : $([ "$pow" = 1 ] && echo ON || echo OFF)"
    echo "Mode  : ${M[$mode]:-$mode}   Set: $stemp°C   Fan: $f_rate   Swing: $f_dir"
    echo "Room  : $(get htemp "$sens")°C  $(get hhum "$sens")%RH   Outdoor: $(get otemp "$sens")°C" ;;
  on)    pow=1; send ;;
  off)   pow=0; send ;;
  temp)  stemp="${2:?temperature}"; send ;;
  swing) f_dir="${2:?0=off 1=vertical 2=horizontal 3=both}"; send ;;
  mode)
    case "${2:-}" in auto) mode=1;; dry) mode=2;; cool) mode=3;; heat) mode=4;; fan) mode=6;; *) echo "bad mode"; exit 1;; esac
    # each mode remembers its own temperature/humidity (dtN / dhN)
    stemp=$(get "dt$mode" "$ctrl"); shum=$(get "dh$mode" "$ctrl")
    [ "$mode" = 6 ] && { stemp=--; shum=--; }
    send ;;
  fan)
    case "${2:-}" in auto) f_rate=A;; silent) f_rate=B;; [1-5]) f_rate=$(( $2 + 2 ));; *) echo "bad fan"; exit 1;; esac
    send ;;
  *) echo "usage: $0 register <KEY> | status | on | off | temp N | mode X | fan X | swing N"; exit 1 ;;
esac
