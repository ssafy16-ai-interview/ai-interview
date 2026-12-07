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

COPY app app
RUN useradd --create-home --uid 10001 vision
USER vision

ENV VISION_MODEL_DIR=/srv/vision/models
EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s \
    CMD python -c "import sys, urllib.request; sys.exit(urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=3).status != 200)"
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
