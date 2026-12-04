"""호환용 별칭. 규칙 본문은 서비스 코드 vision/app/detectors/rules.py 로 옮겼다(AI-02).

실험 스크립트와 테스트는 계속 `import behavior_rules as br` 로 같은 모듈을 쓴다.
"""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))  # vision/

from app.detectors import rules as _rules  # noqa: E402

sys.modules[__name__] = _rules
