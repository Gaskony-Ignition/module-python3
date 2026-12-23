package com.gaskony.python3.client;

import com.gaskony.python3.Constants;
import com.gaskony.python3.Python3ClientFunctions;
import com.gaskony.python3.Python3Rpc;
import com.inductiveautomation.ignition.client.gateway_interface.GatewayConnection;
import com.inductiveautomation.ignition.common.rpc.proto.ProtoRpcSerializer;
import com.inductiveautomation.ignition.common.script.ScriptManager;
import com.inductiveautomation.ignition.common.script.hints.PropertiesFileDocProvider;
import com.inductiveautomation.vision.api.client.AbstractClientModuleHook;

/**
 * Vision client scope. Registers {@code system.python3.*} so a Vision window script can call
 * Python 3 as a gateway script can; each call goes to the gateway over module RPC.
 */
public class ClientHook extends AbstractClientModuleHook {

    @Override
    public void initializeScriptManager(ScriptManager manager) {
        super.initializeScriptManager(manager);
        manager.addScriptModule("system.python3",
                new Python3ClientFunctions(() -> GatewayConnection.getRpcInterface(
                        ProtoRpcSerializer.DEFAULT_INSTANCE, Constants.MODULE_ID, Python3Rpc.class)),
                new PropertiesFileDocProvider());
    }
}
