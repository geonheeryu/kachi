"""로컬 Kafka의 compose 파일이 데이터를 volume에 쓰는지 확인한다."""

import re
import unittest
from pathlib import Path

COMPOSE = Path(__file__).resolve().parents[3] / "infra" / "docker-compose.kafka.yml"


class KafkaDataVolumeTest(unittest.TestCase):
    def test_log_dirs_is_on_the_data_volume(self):
        """로그 디렉터리를 정하지 않으면 이미지가 컨테이너 안의 /tmp에 쓴다."""
        text = COMPOSE.read_text(encoding="utf-8")
        mount = re.search(r"(?m)^\s+- kafka-data:(\S+)$", text)
        log_dirs = re.search(r"(?m)^\s+KAFKA_LOG_DIRS: (\S+)$", text)

        self.assertIsNotNone(mount)
        self.assertIsNotNone(log_dirs, "KAFKA_LOG_DIRS가 없다")
        self.assertEqual(mount.group(1), log_dirs.group(1))


if __name__ == "__main__":
    unittest.main()
