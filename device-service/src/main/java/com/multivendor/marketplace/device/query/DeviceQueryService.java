package com.multivendor.marketplace.device.query;

import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.persistence.Cursors;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.device.DeviceErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DeviceQueryService {

    private final DeviceQueryMapper mapper;

    @Transactional(readOnly = true)
    public List<DeviceRows.DeviceRow> devices(UUID userId) {
        return mapper.findDevices(userId);
    }

    @Transactional(readOnly = true)
    public DeviceRows.DeviceRow device(UUID userId, UUID id) {
        DeviceRows.DeviceRow row = mapper.findDevice(userId, id);
        if (row == null) {
            throw new BusinessException(DeviceErrorCode.DEVICE_NOT_FOUND);
        }
        return row;
    }

    /** Newest first, keyset-paginated. */
    @Transactional(readOnly = true)
    public CursorPage<DeviceRows.LoginEventRow> loginEvents(DeviceQueryMapper.LoginEventFilter filter, String cursor, int size) {
        Cursors.Position after = Cursors.decode(cursor);
        List<DeviceRows.LoginEventRow> rows = mapper.findLoginEvents(filter, after == null ? null : after.at(),
                after == null ? null : after.id(), size + 1);
        boolean hasMore = rows.size() > size;
        List<DeviceRows.LoginEventRow> slice = hasMore ? rows.subList(0, size) : rows;
        return new CursorPage<>(List.copyOf(slice), hasMore ? Cursors.encode(slice.getLast().occurredAt(), slice.getLast().id()) : null, hasMore);
    }
}
