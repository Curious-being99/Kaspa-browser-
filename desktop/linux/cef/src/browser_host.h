#pragma once
#include <string>

class BrowserHost {
public:
    static void init();
    static std::string executeJs(const std::string& script);
};
