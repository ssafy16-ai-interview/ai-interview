# vision-api: 녹화 중 프레임을 WebSocket 으로 받아 실시간 추론한다. 빌드: vision 폴더에서 docker build -t vision-api .
FROM python:3.12-slim

# mediapipe(opencv-contrib-python·GPU 대리자 로딩)가 libGL·EGL·GLES·glib 를 찾는다
RUN apt-get update \
    && apt-get install -y --no-install-recommends libgl1 libegl1 libgles2 libglib2.0-0 \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /srv/vision
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

# 모델 파일은 저장소에 없다. 빌드 때 받고 sha256 으로 확인한다
COPY experiments/scripts/download_models.py experiments/scripts/download_models.py
RUN python experiments/scripts/download_models.py

# Whisper small(약 0.5GB)도 빌드 때 받는다. 커밋은 app/service/audio.py 의 MODEL_REVISION 과 같아야 한다
# (다르면 실행 때 모델을 못 찾아 /health 의 stt 가 false 가 된다)
ARG WHISPER_REVISION=536b0662742c02347bc0e980a01041f333bce120
RUN python -c "from faster_whisper.utils import download_model; download_model('small', cache_dir='/srv/vision/models/whisper', revision='${WHISPER_REVISION}')"
RUN python -c "from faster_whisper.utils import download_model; download_model('base', cache_dir='/srv/vision/models/whisper', revision='ebe41f70d5b6dfa9166e2c581c45c9c0cfc57b66')"
RUN python -c "from faster_whisper.utils import download_model; download_model('tiny', cache_dir='/srv/vision/models/whisper', revision='d90ca5fe260221311c53c58e660288d3deb8d356')" \
    && find /srv/vision/models/whisper -path '*/trees/*' -type f -exec chmod a+r {} +

COPY app app
RUN useradd --create-home --uid 10001 vision
USER vision

ENV VISION_MODEL_DIR=/srv/vision/models \
    STT_MODEL_DIR=/srv/vision/models/whisper \
    HF_HUB_OFFLINE=1
EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s \
    CMD python -c "import sys, urllib.request; sys.exit(urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=3).status != 200)"
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
