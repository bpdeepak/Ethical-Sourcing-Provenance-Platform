package com.ethicalsource.compliance.views;

import com.ethicalsource.platform.events.IncomingEvent;

/** Published inside the view transaction, after a new supplier event updated the views. */
public record SupplierEventReceived(IncomingEvent event) {}
