#pragma once
#include <string>

class WalletBridge {
public:
    static std::string signTransaction(const std::string& txJson) {
        return "webkit-signed-stub";
    }
};
