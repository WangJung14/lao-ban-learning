package com.laoban.learning.application.port.out;

import com.laoban.learning.domain.D1Authoring.Apply;
import com.laoban.learning.domain.D1Authoring.Create;
import com.laoban.learning.domain.D1Authoring.Page;

public interface D1AuthoringCodec {
    Create create(byte[] raw);

    Apply apply(byte[] raw);

    String page(
            Page page,
            java.util.Map<
                            java.util.UUID,
                            java.util.List<com.laoban.learning.domain.D1Editorial.View>>
                    views);
}
