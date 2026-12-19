package me.rgunny.kachi.notification.routing.support

import com.github.dockerjava.api.command.InspectContainerResponse
import org.testcontainers.images.builder.Transferable
import org.testcontainers.kafka.KafkaContainer

/**
 * 시작 스크립트의 복사가 끝난 뒤에 스크립트를 실행하는 Kafka 컨테이너.
 *
 * [KafkaContainer]의 기본 명령은 스크립트 파일이 보이면 바로 실행해, 복사 중이면 exit 126(Text file busy)으로 종료된다(testcontainers-java#11682).
 */
class TestKafkaContainer(imageName: String) : KafkaContainer(imageName) {

    init {
        withCommand("sh", "-c", "while [ ! -f $COPIED_MARKER ]; do sleep 0.1; done; $STARTER_SCRIPT")
    }

    override fun containerIsStarting(containerInfo: InspectContainerResponse) {
        super.containerIsStarting(containerInfo)
        copyFileToContainer(Transferable.of(""), COPIED_MARKER)
    }

    private companion object {
        /** [KafkaContainer]가 시작 스크립트를 복사하는 경로. */
        const val STARTER_SCRIPT = "/tmp/testcontainers_start.sh"

        /** 시작 스크립트의 복사가 끝났음을 알리는 빈 파일의 경로. */
        const val COPIED_MARKER = "/tmp/testcontainers_start.copied"
    }
}
