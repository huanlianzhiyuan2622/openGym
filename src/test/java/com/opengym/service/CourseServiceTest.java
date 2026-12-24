package com.opengym.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.opengym.course.CourseQueue;
import com.opengym.mapper.CourseMapper;
import com.opengym.service.CourseService.Draft;
import com.opengym.service.impl.CourseServiceImpl;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

class CourseServiceTest {
    private final CourseMapper courseMapper = mock(CourseMapper.class);
    private final CourseQueue queue = mock(CourseQueue.class);
    private final CourseService service = new CourseServiceImpl(courseMapper, queue,
            mock(TransactionTemplate.class), Set.of(1L));

    @Test
    void rejectInvalidPublicationBeforeWriting() {
        long now = System.currentTimeMillis();
        Draft invalid = new Draft("瑜伽", "王教练", "二楼", 5, now + 20000, now + 10000, now + 30000);
        assertEquals(403, assertThrows(ResponseStatusException.class,
                () -> service.publish(2, invalid)).getStatusCode().value());
        assertEquals(403, assertThrows(ResponseStatusException.class,
                () -> service.close(2, 1)).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> service.publish(1, invalid)).getStatusCode().value());
        verifyNoInteractions(courseMapper, queue);
    }

    @Test
    void hotPathRequiresNoSqlAndKeepsTheSameTicket() {
        String ticket = UUID.randomUUID().toString();
        when(queue.grab(1, 2)).thenReturn("EARLY", ticket + ":1000-0", ticket);
        assertEquals("EARLY", service.grab(2, 1).status());
        assertEquals(new CourseService.Result(ticket, "PENDING"), service.grab(2, 1));
        assertEquals(new CourseService.Result(ticket, "CONFIRMED"), service.grab(2, 1));
        verifyNoInteractions(courseMapper);
    }
}
