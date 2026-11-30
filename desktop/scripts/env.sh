# PC 앱 개발 환경(bash): `source desktop/scripts/env.sh`
# JDK 17·Gradle은 저장소 공통(scripts/env.sh), Node 22는 ~/opt/node(없으면 PATH의 node).
_gloss_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
source "$_gloss_root/scripts/env.sh"
if [ -x "$HOME/opt/node/bin/node" ]; then
  case ":$PATH:" in *":$HOME/opt/node/bin:"*) ;; *) PATH="$HOME/opt/node/bin:$PATH" ;; esac
  export PATH
fi
unset _gloss_root
