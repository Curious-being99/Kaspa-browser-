#include <iostream>
#include "browser_host.h"

int main(int argc, char* argv[]) {
    BrowserHost::init();
    std::cout << "Kazium CEF Browser Initialized" << std::endl;
    return 0;
}
